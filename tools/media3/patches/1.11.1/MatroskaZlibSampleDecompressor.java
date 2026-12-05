/*
 * Copyright (C) 2026 The Android Open Source Project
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
package androidx.media3.extractor.mkv;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.ParserException;
import androidx.media3.common.util.ParsableByteArray;
import androidx.media3.common.util.Util;
import androidx.media3.extractor.ExtractorInput;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Reusable, bounded zlib inflater for Matroska {@code ContentCompAlgo=0} samples.
 *
 * <p>Buffers and the {@link Inflater} are reused across samples. A per-sample output cap and
 * no-progress checks prevent malformed compressed data from causing unbounded allocation or a
 * decompression loop.
 */
/* package */ final class MatroskaZlibSampleDecompressor {

  private static final int INITIAL_DECOMPRESSED_CAPACITY = 512;
  private static final int MAXIMUM_COMPRESSED_SAMPLE_SIZE = 1 * 1024 * 1024;
  private static final int MAXIMUM_DECOMPRESSED_SAMPLE_SIZE = 4 * 1024 * 1024;

  private final int maximumCompressedSampleSize;
  private final int maximumDecompressedSampleSize;
  private byte[] compressedBuffer = Util.EMPTY_BYTE_ARRAY;
  private byte[] decompressedBuffer;
  private final ParsableByteArray decompressedSample = new ParsableByteArray();

  @Nullable private Inflater inflater;

  MatroskaZlibSampleDecompressor() {
    this(MAXIMUM_COMPRESSED_SAMPLE_SIZE, MAXIMUM_DECOMPRESSED_SAMPLE_SIZE);
  }

  /** Package-private limit override keeps expansion-limit tests small and deterministic. */
  MatroskaZlibSampleDecompressor(int maximumDecompressedSampleSize) {
    this(MAXIMUM_COMPRESSED_SAMPLE_SIZE, maximumDecompressedSampleSize);
  }

  /** Package-private compressed/decompressed limits allow deterministic boundary tests. */
  MatroskaZlibSampleDecompressor(
      int maximumCompressedSampleSize, int maximumDecompressedSampleSize) {
    if (maximumCompressedSampleSize <= 0
        || maximumCompressedSampleSize > MAXIMUM_COMPRESSED_SAMPLE_SIZE
        || maximumDecompressedSampleSize <= 0
        || maximumDecompressedSampleSize > MAXIMUM_DECOMPRESSED_SAMPLE_SIZE) {
      throw new IllegalArgumentException("Invalid zlib sample size limits");
    }
    this.maximumCompressedSampleSize = maximumCompressedSampleSize;
    this.maximumDecompressedSampleSize = maximumDecompressedSampleSize;
    decompressedBuffer =
        new byte[Math.min(INITIAL_DECOMPRESSED_CAPACITY, maximumDecompressedSampleSize)];
  }

  public void release() {
    if (inflater != null) {
      inflater.end();
      inflater = null;
    }
  }

  public ParsableByteArray decompress(ExtractorInput input, int compressedSize) throws IOException {
    if (compressedSize <= 0 || compressedSize > maximumCompressedSampleSize) {
      throw malformed("Zlib-compressed Matroska sample exceeds the input size limit", null);
    }
    long inputPosition = input.getPosition();
    long inputLength = input.getLength();
    if (inputPosition < 0
        || (inputLength != C.LENGTH_UNSET
            && (inputPosition > inputLength || compressedSize > inputLength - inputPosition))) {
      throw malformed("Zlib-compressed Matroska sample exceeds the remaining input", null);
    }
    // Validate the declared sample length against the actual remaining source before allocating.
    ensureCompressedCapacity(compressedSize);
    input.readFully(compressedBuffer, /* offset= */ 0, compressedSize);
    return inflate(compressedBuffer, /* offset= */ 0, compressedSize);
  }

  /** Visible for unit tests that exercise the inflater without an {@link ExtractorInput}. */
  public ParsableByteArray decompress(byte[] compressed, int offset, int length)
      throws ParserException {
    if (compressed == null
        || offset < 0
        || length <= 0
        || offset > compressed.length - length
        || length > maximumCompressedSampleSize) {
      throw malformed("Invalid or oversized zlib-compressed Matroska sample", /* cause= */ null);
    }
    return inflate(compressed, offset, length);
  }

  private ParsableByteArray inflate(byte[] compressed, int offset, int length)
      throws ParserException {
    Inflater activeInflater = inflater;
    if (activeInflater == null) {
      activeInflater = new Inflater();
      inflater = activeInflater;
    } else {
      activeInflater.reset();
    }
    activeInflater.setInput(compressed, offset, length);

    int totalOut = 0;
    try {
      while (!activeInflater.finished()) {
        if (activeInflater.needsDictionary()) {
          throw malformed(
              "Zlib sample uses an unsupported preset dictionary", /* cause= */ null);
        }
        if (activeInflater.needsInput()) {
          break;
        }
        if (totalOut == decompressedBuffer.length) {
          if (totalOut >= maximumDecompressedSampleSize) {
            throw malformed(
                "Zlib-compressed Matroska sample exceeds the decompressed size limit",
                /* cause= */ null);
          }
          int nextCapacity =
              (int)
                  Math.min(
                      maximumDecompressedSampleSize,
                      Math.max((long) decompressedBuffer.length * 2, totalOut + 1L));
          ensureDecompressedCapacity(nextCapacity);
        }

        int remainingBeforeInflate = activeInflater.getRemaining();
        int count =
            activeInflater.inflate(
                decompressedBuffer, totalOut, decompressedBuffer.length - totalOut);
        if (count > 0) {
          totalOut += count;
        } else if (activeInflater.needsDictionary()) {
          throw malformed(
              "Zlib sample uses an unsupported preset dictionary", /* cause= */ null);
        } else if (activeInflater.needsInput()) {
          break;
        } else if (!activeInflater.finished()
            && activeInflater.getRemaining() == remainingBeforeInflate) {
          throw malformed("Zlib inflater made no progress", /* cause= */ null);
        }
      }
    } catch (DataFormatException e) {
      throw malformed("Failed to inflate zlib-compressed Matroska sample", e);
    }

    if (!activeInflater.finished()) {
      throw malformed(
          "Zlib-compressed Matroska sample did not decompress completely", /* cause= */ null);
    }
    if (activeInflater.getRemaining() != 0) {
      throw malformed("Zlib-compressed Matroska sample has trailing bytes", /* cause= */ null);
    }

    decompressedSample.reset(decompressedBuffer, totalOut);
    return decompressedSample;
  }

  private void ensureCompressedCapacity(int requiredLength) throws ParserException {
    if (requiredLength < 0 || requiredLength > maximumCompressedSampleSize) {
      throw malformed("Zlib-compressed Matroska sample exceeds the input size limit", null);
    }
    if (compressedBuffer.length < requiredLength) {
      int doubledCapacity =
          compressedBuffer.length == 0
              ? requiredLength
              : Math.min(maximumCompressedSampleSize, compressedBuffer.length * 2);
      compressedBuffer = Arrays.copyOf(compressedBuffer, Math.max(requiredLength, doubledCapacity));
    }
  }

  private void ensureDecompressedCapacity(int requiredLength) throws ParserException {
    if (requiredLength < 0 || requiredLength > maximumDecompressedSampleSize) {
      throw malformed(
          "Zlib-compressed Matroska sample exceeds the decompressed size limit", null);
    }
    if (decompressedBuffer.length < requiredLength) {
      long doubledCapacity = Math.max((long) decompressedBuffer.length * 2, requiredLength);
      int newCapacity = (int) Math.min(maximumDecompressedSampleSize, doubledCapacity);
      if (newCapacity < requiredLength) {
        throw malformed(
            "Zlib-compressed Matroska sample exceeds the decompressed size limit", null);
      }
      decompressedBuffer = Arrays.copyOf(decompressedBuffer, newCapacity);
    }
  }

  private static ParserException malformed(String message, @Nullable Throwable cause) {
    return ParserException.createForMalformedContainer(message, cause);
  }
}
