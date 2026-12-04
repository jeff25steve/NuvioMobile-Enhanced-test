/*
 * Copyright 2026 The Android Open Source Project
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
package androidx.media3.common;

import static com.google.common.truth.Truth.assertThat;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Regression test for TrueHD codec-string mapping used by MP4/HLS track preparation. */
@RunWith(AndroidJUnit4.class)
public final class TrueHdCodecMimeTypeTest {

  @Test
  public void getMediaMimeType_forMlpaCodec_returnsTrueHd() {
    assertThat(MimeTypes.getMediaMimeType("mlpa")).isEqualTo(MimeTypes.AUDIO_TRUEHD);
  }
}
