/*
 * SPDX-License-Identifier: GPL-3.0-only
 *
 * Nuvio custom FFmpeg downmix extension. The AndroidX Media3 Apache-2.0 notice
 * for the upstream renderer implementation is preserved below.
 */
/*
 * Copyright (C) 2016 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package androidx.media3.decoder.ffmpeg;

import static androidx.media3.exoplayer.audio.AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY;
import static androidx.media3.exoplayer.audio.AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING;
import static androidx.media3.exoplayer.audio.AudioSink.SINK_FORMAT_UNSUPPORTED;
import static com.google.common.base.Preconditions.checkNotNull;

import android.content.Context;
import android.os.Handler;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.TraceUtil;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.AudioSink.SinkFormatSupport;
import androidx.media3.exoplayer.audio.DecoderAudioRenderer;
import androidx.media3.exoplayer.audio.DefaultAudioSink;

/** Decodes and renders audio using FFmpeg. */
@UnstableApi
public final class FfmpegAudioRenderer extends DecoderAudioRenderer<FfmpegAudioDecoder> {

  private static final String TAG = "FfmpegAudioRenderer";

  /** The number of input and output buffers. */
  private static final int NUM_BUFFERS = 16;

  /** The default input buffer size. */
  private static final int DEFAULT_INPUT_BUFFER_SIZE = 960 * 6;

  @Nullable private volatile String requestedOutputLayoutName;
  private volatile int requestedOutputChannelCount;
  private volatile int centerMixLevelDb;
  private volatile boolean downmixNormalizationEnabled;
  private volatile boolean rendererEnabled;
  private volatile boolean downmixActive;
  @Nullable private volatile FfmpegAudioDecoder activeDecoder;

  /**
   * @deprecated Use {@link #FfmpegAudioRenderer(Context)} instead.
   */
  @SuppressWarnings("deprecation") // Calling deprecated constructor.
  @Deprecated
  public FfmpegAudioRenderer() {
    this(/* eventHandler= */ null, /* eventListener= */ null);
  }

  /**
   * Creates a new instance.
   *
   * @param context A context.
   */
  public FfmpegAudioRenderer(Context context) {
    this(context, /* eventHandler= */ null, /* eventListener= */ null);
  }

  /**
   * Creates a new instance.
   *
   * @param eventHandler A handler to use when delivering events to {@code eventListener}. May be
   *     null if delivery of events is not required.
   * @param eventListener A listener of events. May be null if delivery of events is not required.
   * @param audioProcessors Optional {@link AudioProcessor}s that will process audio before output.
   * @deprecated Use {@link #FfmpegAudioRenderer(Context, Handler, AudioRendererEventListener,
   *     AudioProcessor...)} instead.
   */
  @SuppressWarnings("deprecation") // Calling deprecated constructor.
  @Deprecated
  public FfmpegAudioRenderer(
      @Nullable Handler eventHandler,
      @Nullable AudioRendererEventListener eventListener,
      AudioProcessor... audioProcessors) {
    this(
        eventHandler,
        eventListener,
        new DefaultAudioSink.Builder().setAudioProcessors(audioProcessors).build());
  }

  /**
   * Creates a new instance.
   *
   * @param context A context.
   * @param eventHandler A handler to use when delivering events to {@code eventListener}. May be
   *     null if delivery of events is not required.
   * @param eventListener A listener of events. May be null if delivery of events is not required.
   * @param audioProcessors Optional {@link AudioProcessor}s that will process audio before output.
   */
  public FfmpegAudioRenderer(
      Context context,
      @Nullable Handler eventHandler,
      @Nullable AudioRendererEventListener eventListener,
      AudioProcessor... audioProcessors) {
    this(
        eventHandler,
        eventListener,
        new DefaultAudioSink.Builder(context).setAudioProcessors(audioProcessors).build());
  }

  /**
   * Creates a new instance.
   *
   * @param eventHandler A handler to use when delivering events to {@code eventListener}. May be
   *     null if delivery of events is not required.
   * @param eventListener A listener of events. May be null if delivery of events is not required.
   * @param audioSink The sink to which audio will be output.
   */
  public FfmpegAudioRenderer(
      @Nullable Handler eventHandler,
      @Nullable AudioRendererEventListener eventListener,
      AudioSink audioSink) {
    super(eventHandler, eventListener, audioSink);
  }

  @Override
  public String getName() {
    return TAG;
  }

  @Override
  protected void onEnabled(boolean joining, boolean mayRenderStartOfStream)
      throws ExoPlaybackException {
    super.onEnabled(joining, mayRenderStartOfStream);
    rendererEnabled = true;
  }

  @Override
  protected void onDisabled() {
    try {
      super.onDisabled();
    } finally {
      rendererEnabled = false;
      activeDecoder = null;
      downmixActive = false;
    }
  }

  @Override
  protected @C.FormatSupport int supportsFormatInternal(Format format) {
    String mimeType = checkNotNull(format.sampleMimeType);
    if (!FfmpegLibrary.isAvailable() || !MimeTypes.isAudio(mimeType)) {
      return C.FORMAT_UNSUPPORTED_TYPE;
    }
    if (!FfmpegLibrary.supportsFormat(mimeType)) {
      return C.FORMAT_UNSUPPORTED_SUBTYPE;
    }
    if (format.cryptoType != C.CRYPTO_TYPE_NONE) {
      return C.FORMAT_UNSUPPORTED_DRM;
    }
    // Some elementary streams (notably TrueHD) do not expose a channel layout until decoding.
    if (format.channelCount <= 0 || format.sampleRate <= 0) {
      return C.FORMAT_HANDLED;
    }
    int outputChannelCount = resolveOutputChannelCount(format.channelCount, requestedOutputChannelCount);
    boolean requestDownmix = shouldRequestDownmix(format.channelCount, outputChannelCount);
    return resolveOutputEncoding(format, outputChannelCount, requestDownmix) == Format.NO_VALUE
        ? C.FORMAT_UNSUPPORTED_SUBTYPE
        : C.FORMAT_HANDLED;
  }

  @Override
  public @AdaptiveSupport int supportsMixedMimeTypeAdaptation() {
    return ADAPTIVE_NOT_SEAMLESS;
  }

  @Override
  protected FfmpegAudioDecoder createDecoder(Format format, @Nullable CryptoConfig cryptoConfig)
      throws FfmpegDecoderException {
    TraceUtil.beginSection("createFfmpegAudioDecoder");
    try {
      int initialInputBufferSize =
          format.maxInputSize != Format.NO_VALUE ? format.maxInputSize : DEFAULT_INPUT_BUFFER_SIZE;
      int outputChannelCount = resolveOutputChannelCount(format.channelCount, requestedOutputChannelCount);
      boolean requestDownmix = shouldRequestDownmix(format.channelCount, outputChannelCount);
      int resolvedOutputEncoding =
          resolveOutputEncoding(format, outputChannelCount, requestDownmix);
      if (resolvedOutputEncoding == Format.NO_VALUE) {
        throw new FfmpegDecoderException("Audio sink cannot accept FFmpeg PCM output.");
      }
      @C.PcmEncoding int outputEncoding = resolvedOutputEncoding;
      FfmpegAudioDecoder decoder =
          new FfmpegAudioDecoder(
              format,
              NUM_BUFFERS,
              NUM_BUFFERS,
              initialInputBufferSize,
              outputChannelCount,
              resolveRequestedOutputLayoutName(
                  requestedOutputLayoutName, format.channelCount, outputChannelCount),
              outputEncoding);
      decoder.setCenterMixLevelDb(centerMixLevelDb);
      decoder.setDownmixNormalizationEnabled(
          downmixNormalizationEnabled && outputEncoding == C.ENCODING_PCM_FLOAT);
      downmixActive = requestDownmix;
      activeDecoder = decoder;
      return decoder;
    } finally {
      TraceUtil.endSection();
    }
  }

  @Override
  protected Format getOutputFormat(FfmpegAudioDecoder decoder) {
    checkNotNull(decoder);
    return new Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setChannelCount(decoder.getChannelCount())
        .setSampleRate(decoder.getSampleRate())
        .setPcmEncoding(decoder.getEncoding())
        .build();
  }

  /**
   * Returns whether the renderer's {@link AudioSink} supports the PCM format that will be output
   * from the decoder for the given input format and requested output encoding.
   */
  private boolean sinkSupportsFormat(Format inputFormat, @C.PcmEncoding int pcmEncoding) {
    return sinkSupportsFormat(inputFormat, pcmEncoding, inputFormat.channelCount);
  }

  private boolean sinkSupportsFormat(
      Format inputFormat, @C.PcmEncoding int pcmEncoding, int outputChannelCount) {
    if (outputChannelCount <= 0 || inputFormat.sampleRate <= 0) {
      return false;
    }
    return sinkSupportsFormat(
        Util.getPcmFormat(pcmEncoding, outputChannelCount, inputFormat.sampleRate));
  }

  static int resolveOutputChannelCount(int inputChannelCount, int requestedOutputChannelCount) {
    int knownInputChannelCount = Math.max(0, inputChannelCount);
    int requestedChannelCount = Math.max(0, requestedOutputChannelCount);
    if (requestedChannelCount == 0) {
      return knownInputChannelCount;
    }
    // Preserve the requested PCM target until the first decoded frame reveals
    // the real source layout (notably for TrueHD streams with incomplete
    // container metadata). The native resampler only applies it when needed.
    return knownInputChannelCount == 0
        ? requestedChannelCount
        : Math.min(knownInputChannelCount, requestedChannelCount);
  }

  @Nullable
  static String resolveRequestedOutputLayoutName(
      @Nullable String requestedLayoutName, int inputChannelCount, int outputChannelCount) {
    if (requestedLayoutName == null
        || outputChannelCount <= 0
        || (inputChannelCount > 0 && outputChannelCount >= inputChannelCount)) {
      return null;
    }
    return requestedLayoutName;
  }

  private static boolean shouldRequestDownmix(int inputChannelCount, int outputChannelCount) {
    return inputChannelCount > 0 && outputChannelCount > 0 && outputChannelCount < inputChannelCount;
  }

  private int resolveOutputEncoding(
      Format inputFormat, int outputChannelCount, boolean requestDownmix) {
    if (inputFormat.channelCount <= 0 || inputFormat.sampleRate <= 0) {
      return C.ENCODING_PCM_16BIT;
    }
    if (requestDownmix) {
      if (sinkSupportsFormat(inputFormat, C.ENCODING_PCM_FLOAT, outputChannelCount)) {
        return C.ENCODING_PCM_FLOAT;
      }
      if (sinkSupportsFormat(inputFormat, C.ENCODING_PCM_16BIT, outputChannelCount)) {
        return C.ENCODING_PCM_16BIT;
      }
      return Format.NO_VALUE;
    }
    if (shouldOutputFloat(inputFormat)) {
      return C.ENCODING_PCM_FLOAT;
    }
    return sinkSupportsFormat(inputFormat, C.ENCODING_PCM_16BIT, outputChannelCount)
        ? C.ENCODING_PCM_16BIT
        : Format.NO_VALUE;
  }

  /** Selects a downmix output layout for the next decoder instance. */
  public void setAudioOutputChannels(@Nullable String layoutName, int channelCount) {
    requestedOutputLayoutName = layoutName;
    requestedOutputChannelCount = Math.max(0, channelCount);
  }

  /** Updates the user offset applied to the stream's center-mix metadata. */
  public void setCenterMixLevelDb(int centerMixLevelDb) {
    this.centerMixLevelDb = Math.max(-32, Math.min(32, centerMixLevelDb));
    FfmpegAudioDecoder decoder = activeDecoder;
    if (decoder != null) {
      decoder.setCenterMixLevelDb(this.centerMixLevelDb);
    }
  }

  /** Enables or disables peak normalization for downmixed float output. */
  public void setDownmixNormalizationEnabled(boolean enabled) {
    downmixNormalizationEnabled = enabled;
    FfmpegAudioDecoder decoder = activeDecoder;
    if (decoder != null) {
      decoder.setDownmixNormalizationEnabled(enabled && decoder.getEncoding() == C.ENCODING_PCM_FLOAT);
    }
  }

  /** Returns whether the active FFmpeg decoder is currently downmixing. */
  public boolean isCenterMixActive() {
    return rendererEnabled && activeDecoder != null && downmixActive;
  }

  /** Returns whether an FFmpeg audio decoder is currently active. */
  public boolean isAudioPathActive() {
    return rendererEnabled && activeDecoder != null;
  }

  /** Returns the active decoder's exact FFmpeg version and codec name, or null when inactive. */
  @Nullable
  public String getActiveDecoderName() {
    FfmpegAudioDecoder decoder = activeDecoder;
    return rendererEnabled && decoder != null ? decoder.getName() : null;
  }

  /** Returns decoded PCM channels after the first output frame, or zero if not yet known. */
  public int getActiveOutputChannelCount() {
    FfmpegAudioDecoder decoder = activeDecoder;
    return rendererEnabled && decoder != null ? decoder.getChannelCount() : 0;
  }

  /** Returns decoded PCM sample rate after the first output frame, or zero if not yet known. */
  public int getActiveOutputSampleRate() {
    FfmpegAudioDecoder decoder = activeDecoder;
    return rendererEnabled && decoder != null ? decoder.getSampleRate() : 0;
  }

  /** Returns the decoded PCM encoding, or {@link C#NO_VALUE} when the decoder is inactive. */
  public int getActiveOutputEncoding() {
    FfmpegAudioDecoder decoder = activeDecoder;
    return rendererEnabled && decoder != null ? decoder.getEncoding() : Format.NO_VALUE;
  }

  private boolean shouldOutputFloat(Format inputFormat) {
    if (!sinkSupportsFormat(inputFormat, C.ENCODING_PCM_16BIT)) {
      // We have no choice because the sink doesn't support 16-bit integer PCM.
      return true;
    }

    @SinkFormatSupport
    int formatSupport =
        getSinkFormatSupport(
            Util.getPcmFormat(
                C.ENCODING_PCM_FLOAT, inputFormat.channelCount, inputFormat.sampleRate));
    switch (formatSupport) {
      case SINK_FORMAT_SUPPORTED_DIRECTLY:
        // AC-3 is always 16-bit, so there's no point using floating point. Assume that it's worth
        // using for all other formats.
        return !MimeTypes.AUDIO_AC3.equals(inputFormat.sampleMimeType);
      case SINK_FORMAT_UNSUPPORTED:
      case SINK_FORMAT_SUPPORTED_WITH_TRANSCODING:
      default:
        // Always prefer 16-bit PCM if the sink does not provide direct support for floating point.
        return false;
    }
  }
}
