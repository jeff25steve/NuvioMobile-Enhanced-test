/*
 * Copyright 2026 Nuvio contributors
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
package androidx.media3.extractor.mp4;

import static com.google.common.truth.Truth.assertThat;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.container.Mp4Box;
import androidx.media3.extractor.GaplessInfoHolder;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.google.common.primitives.ImmutableLongArray;
import com.google.common.primitives.Ints;
import java.nio.ByteBuffer;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Regression tests for AAC gapless metadata when MP4 stts shortens its final sample. */
@RunWith(AndroidJUnit4.class)
public final class Mp4AacGaplessPaddingTest {

  @Test
  public void parseStbl_withAacEditListAndShortenedLastSample_populatesEncoderPadding()
      throws Exception {
    Track track =
        createAudioTrack(
            MimeTypes.AUDIO_AAC,
            /* timescale= */ 44_100,
            /* movieTimescale= */ 44_100,
            /* editListMediaTime= */ 1_024,
            /* editListDuration= */ 132_357);
    // 130 full AAC frames followed by a final stts entry shortened to 261 samples.
    Mp4Box.ContainerBox stblBox = createAudioStblBox(/* sampleCount= */ 131, 130, 1_024, 1, 261);
    GaplessInfoHolder gaplessInfoHolder = new GaplessInfoHolder();

    BoxParser.TrackSampleTable sampleTable =
        BoxParser.parseStbl(track, stblBox, gaplessInfoHolder, /* omitTrackSampleTable= */ false);

    assertThat(sampleTable.sampleCount).isEqualTo(131);
    assertThat(gaplessInfoHolder.encoderDelay).isEqualTo(1_024);
    assertThat(gaplessInfoHolder.encoderPadding).isEqualTo(763);
  }

  @Test
  public void parseStbl_withAacShortenedLastSampleAndCoarseMovieTimescale_populatesExactPadding()
      throws Exception {
    // FFmpeg normally writes a 1000 Hz movie timescale, making the edit duration approximate.
    Track track =
        createAudioTrack(
            MimeTypes.AUDIO_AAC,
            /* timescale= */ 44_100,
            /* movieTimescale= */ 1_000,
            /* editListMediaTime= */ 1_024,
            /* editListDuration= */ 3_001);
    Mp4Box.ContainerBox stblBox = createAudioStblBox(/* sampleCount= */ 131, 130, 1_024, 1, 261);
    GaplessInfoHolder gaplessInfoHolder = new GaplessInfoHolder();

    BoxParser.TrackSampleTable sampleTable =
        BoxParser.parseStbl(track, stblBox, gaplessInfoHolder, /* omitTrackSampleTable= */ false);

    assertThat(sampleTable.sampleCount).isEqualTo(131);
    assertThat(gaplessInfoHolder.encoderDelay).isEqualTo(1_024);
    assertThat(gaplessInfoHolder.encoderPadding).isEqualTo(763);
  }

  @Test
  public void parseStbl_withAacShortenedLastSampleAndShorterEditList_includesEditTrimInPadding()
      throws Exception {
    Track track =
        createAudioTrack(
            MimeTypes.AUDIO_AAC,
            /* timescale= */ 44_100,
            /* movieTimescale= */ 44_100,
            /* editListMediaTime= */ 1_024,
            /* editListDuration= */ 131_333);
    Mp4Box.ContainerBox stblBox = createAudioStblBox(/* sampleCount= */ 131, 130, 1_024, 1, 261);
    GaplessInfoHolder gaplessInfoHolder = new GaplessInfoHolder();

    BoxParser.TrackSampleTable sampleTable =
        BoxParser.parseStbl(track, stblBox, gaplessInfoHolder, /* omitTrackSampleTable= */ false);

    assertThat(sampleTable.sampleCount).isEqualTo(131);
    assertThat(gaplessInfoHolder.encoderDelay).isEqualTo(1_024);
    assertThat(gaplessInfoHolder.encoderPadding).isEqualTo(763 + 1_024);
  }

  @Test
  public void parseStbl_withAacEditListAndTimestampGapBeforeLastSample_doesNotAddGapToPadding()
      throws Exception {
    Track track =
        createAudioTrack(
            MimeTypes.AUDIO_AAC,
            /* timescale= */ 44_100,
            /* movieTimescale= */ 44_100,
            /* editListMediaTime= */ 1_024,
            /* editListDuration= */ 3_072);
    // A real timestamp gap before the last sample must not be mistaken for an abbreviated frame.
    Mp4Box.ContainerBox stblBox =
        createAudioStblBox(/* sampleCount= */ 3, 1, 1_024, 1, 2_048, 1, 1_024);
    GaplessInfoHolder gaplessInfoHolder = new GaplessInfoHolder();

    BoxParser.TrackSampleTable sampleTable =
        BoxParser.parseStbl(track, stblBox, gaplessInfoHolder, /* omitTrackSampleTable= */ false);

    assertThat(sampleTable.sampleCount).isEqualTo(3);
    assertThat(gaplessInfoHolder.encoderDelay).isEqualTo(1_024);
    assertThat(gaplessInfoHolder.encoderPadding).isEqualTo(0);
  }

  @Test
  public void parseStbl_withAacEditListAndOnlyTwoSamples_doesNotAdjustEncoderPadding()
      throws Exception {
    Track track =
        createAudioTrack(
            MimeTypes.AUDIO_AAC,
            /* timescale= */ 44_100,
            /* movieTimescale= */ 44_100,
            /* editListMediaTime= */ 1_024,
            /* editListDuration= */ 2_048);
    // Two samples cannot distinguish an abbreviated last sample from a gap before it.
    Mp4Box.ContainerBox stblBox = createAudioStblBox(/* sampleCount= */ 2, 1, 2_048, 1, 1_024);
    GaplessInfoHolder gaplessInfoHolder = new GaplessInfoHolder();

    BoxParser.TrackSampleTable sampleTable =
        BoxParser.parseStbl(track, stblBox, gaplessInfoHolder, /* omitTrackSampleTable= */ false);

    assertThat(sampleTable.sampleCount).isEqualTo(2);
    assertThat(gaplessInfoHolder.encoderDelay).isEqualTo(1_024);
    assertThat(gaplessInfoHolder.encoderPadding).isEqualTo(0);
  }

  @Test
  public void parseStbl_withAacEditListAndLongerLastSample_doesNotAdjustEncoderPadding()
      throws Exception {
    Track track =
        createAudioTrack(
            MimeTypes.AUDIO_AAC,
            /* timescale= */ 44_100,
            /* movieTimescale= */ 44_100,
            /* editListMediaTime= */ 1_024,
            /* editListDuration= */ 3_524);
    Mp4Box.ContainerBox stblBox = createAudioStblBox(/* sampleCount= */ 3, 2, 1_024, 1, 2_500);
    GaplessInfoHolder gaplessInfoHolder = new GaplessInfoHolder();

    BoxParser.TrackSampleTable sampleTable =
        BoxParser.parseStbl(track, stblBox, gaplessInfoHolder, /* omitTrackSampleTable= */ false);

    assertThat(sampleTable.sampleCount).isEqualTo(3);
    assertThat(gaplessInfoHolder.encoderDelay).isEqualTo(1_024);
    assertThat(gaplessInfoHolder.encoderPadding).isEqualTo(0);
  }

  @Test
  public void parseStbl_withAacEditListEndingSlightlyAfterLastSample_clampsEncoderPaddingToZero()
      throws Exception {
    Track track =
        createAudioTrack(
            MimeTypes.AUDIO_AAC,
            /* timescale= */ 44_100,
            /* movieTimescale= */ 44_100,
            /* editListMediaTime= */ 1_024,
            /* editListDuration= */ 2_049);
    Mp4Box.ContainerBox stblBox = createAudioStblBox(/* sampleCount= */ 3, 3, 1_024);
    GaplessInfoHolder gaplessInfoHolder = new GaplessInfoHolder();

    BoxParser.TrackSampleTable sampleTable =
        BoxParser.parseStbl(track, stblBox, gaplessInfoHolder, /* omitTrackSampleTable= */ false);

    assertThat(sampleTable.sampleCount).isEqualTo(3);
    assertThat(gaplessInfoHolder.encoderDelay).isEqualTo(1_024);
    assertThat(gaplessInfoHolder.encoderPadding).isEqualTo(0);
  }

  @Test
  public void parseStbl_withNonAacEditListAndShortenedLastSample_doesNotAdjustEncoderPadding()
      throws Exception {
    Track track =
        createAudioTrack(
            MimeTypes.AUDIO_OPUS,
            /* timescale= */ 48_000,
            /* movieTimescale= */ 48_000,
            /* editListMediaTime= */ 312,
            /* editListDuration= */ 2_088);
    Mp4Box.ContainerBox stblBox = createAudioStblBox(/* sampleCount= */ 3, 2, 960, 1, 480);
    GaplessInfoHolder gaplessInfoHolder = new GaplessInfoHolder();

    BoxParser.TrackSampleTable sampleTable =
        BoxParser.parseStbl(track, stblBox, gaplessInfoHolder, /* omitTrackSampleTable= */ false);

    assertThat(sampleTable.sampleCount).isEqualTo(3);
    assertThat(gaplessInfoHolder.encoderDelay).isEqualTo(312);
    assertThat(gaplessInfoHolder.encoderPadding).isEqualTo(0);
  }

  private static Track createAudioTrack(
      String sampleMimeType,
      int timescale,
      int movieTimescale,
      long editListMediaTime,
      long editListDuration) {
    return new Track.Builder()
        .setType(C.TRACK_TYPE_AUDIO)
        .setTimescale(timescale)
        .setMovieTimescale(movieTimescale)
        .setFormat(new Format.Builder().setSampleMimeType(sampleMimeType).setSampleRate(timescale).build())
        .setEditListDurations(ImmutableLongArray.of(editListDuration))
        .setEditListMediaTimes(ImmutableLongArray.of(editListMediaTime))
        .build();
  }

  /** Creates an stbl with one chunk and supplied (sample_count, sample_delta) stts pairs. */
  private static Mp4Box.ContainerBox createAudioStblBox(int sampleCount, int... sttsEntries) {
    Mp4Box.ContainerBox stblBox = new Mp4Box.ContainerBox(Mp4Box.TYPE_stbl, /* endPosition= */ 0);
    stblBox.add(createFullBox(Mp4Box.TYPE_stsz, 100, sampleCount));
    stblBox.add(createFullBox(Mp4Box.TYPE_stco, 1, 0));
    stblBox.add(createFullBox(Mp4Box.TYPE_stsc, 1, 1, sampleCount, 1));
    stblBox.add(
        createFullBox(
            Mp4Box.TYPE_stts, Ints.concat(new int[] {sttsEntries.length / 2}, sttsEntries)));
    return stblBox;
  }

  private static Mp4Box.LeafBox createFullBox(int type, int... fields) {
    ByteBuffer buffer =
        ByteBuffer.allocate(Mp4Box.FULL_HEADER_SIZE + fields.length * Integer.BYTES)
            .put(new byte[Mp4Box.FULL_HEADER_SIZE]);
    for (int field : fields) {
      buffer.putInt(field);
    }
    return new Mp4Box.LeafBox(type, new ParsableByteArray(buffer.array()));
  }
}
