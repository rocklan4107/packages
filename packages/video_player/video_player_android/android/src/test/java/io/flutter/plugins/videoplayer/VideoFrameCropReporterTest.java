// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

package io.flutter.plugins.videoplayer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import android.media.MediaFormat;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.media3.common.Format;
import io.flutter.plugins.videoplayer.texture.VideoFrameCropReporter;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;

/** Unit tests for {@link VideoFrameCropReporter}. */
@RunWith(RobolectricTestRunner.class)
public class VideoFrameCropReporterTest {
  @Mock private VideoPlayerCallbacks mockCallbacks;

  @Rule public MockitoRule initRule = MockitoJUnit.rule();

  private VideoFrameCropReporter reporter;
  private final Format format = new Format.Builder().build();

  @Before
  public void setUp() {
    reporter = new VideoFrameCropReporter(mockCallbacks, new Handler(Looper.getMainLooper()));
  }

  @NonNull
  private static MediaFormat mediaFormat(int width, int height) {
    MediaFormat mediaFormat = new MediaFormat();
    mediaFormat.setInteger(MediaFormat.KEY_WIDTH, width);
    mediaFormat.setInteger(MediaFormat.KEY_HEIGHT, height);
    return mediaFormat;
  }

  @NonNull
  private static MediaFormat mediaFormat(
      int width, int height, int cropLeft, int cropTop, int cropRight, int cropBottom) {
    MediaFormat mediaFormat = mediaFormat(width, height);
    mediaFormat.setInteger("crop-left", cropLeft);
    mediaFormat.setInteger("crop-top", cropTop);
    mediaFormat.setInteger("crop-right", cropRight);
    mediaFormat.setInteger("crop-bottom", cropBottom);
    return mediaFormat;
  }

  private void renderFrame(MediaFormat mediaFormat) {
    reporter.onVideoFrameAboutToBeRendered(0, 0, format, mediaFormat);
  }

  private static void idleMainLooper() {
    Shadows.shadowOf(Looper.getMainLooper()).idle();
  }

  @Test
  public void cropFromMediaFormatReadsPaddedBufferAndInclusiveCropRect() {
    // 720x1280 decoded into a 736x1280 buffer, as reported in
    // https://github.com/flutter/flutter/issues/159955.
    assertEquals(
        new VideoFrameCropReporter.Crop(736, 1280, 0, 0, 720, 1280),
        VideoFrameCropReporter.Companion.cropFromMediaFormat(
            mediaFormat(736, 1280, 0, 0, 719, 1279)));
  }

  @Test
  public void cropFromMediaFormatReadsOffsetCropRect() {
    assertEquals(
        new VideoFrameCropReporter.Crop(880, 500, 10, 8, 854, 480),
        VideoFrameCropReporter.Companion.cropFromMediaFormat(
            mediaFormat(880, 500, 10, 8, 863, 487)));
  }

  @Test
  public void cropFromMediaFormatUsesWholeBufferWithoutCropRect() {
    assertEquals(
        new VideoFrameCropReporter.Crop(1280, 720, 0, 0, 1280, 720),
        VideoFrameCropReporter.Companion.cropFromMediaFormat(mediaFormat(1280, 720)));
  }

  @Test
  public void cropFromMediaFormatUsesWholeBufferWhenCropRectDoesNotFit() {
    assertEquals(
        new VideoFrameCropReporter.Crop(854, 480, 0, 0, 854, 480),
        VideoFrameCropReporter.Companion.cropFromMediaFormat(
            mediaFormat(854, 480, 0, 0, 863, 479)));
    assertEquals(
        new VideoFrameCropReporter.Crop(854, 480, 0, 0, 854, 480),
        VideoFrameCropReporter.Companion.cropFromMediaFormat(
            mediaFormat(854, 480, 100, 0, 99, 479)));
  }

  @Test
  public void cropFromMediaFormatReturnsNullWithoutBufferSize() {
    assertNull(VideoFrameCropReporter.Companion.cropFromMediaFormat(new MediaFormat()));
    assertNull(VideoFrameCropReporter.Companion.cropFromMediaFormat(mediaFormat(0, 480)));
  }

  @Test
  public void reportsCropOnMainThread() {
    renderFrame(mediaFormat(864, 480, 0, 0, 853, 479));
    verifyNoInteractions(mockCallbacks);

    idleMainLooper();
    verify(mockCallbacks).onTextureCropChanged(864, 480, 0, 0, 854, 480);
  }

  @Test
  public void reportsCropOncePerOutputFormat() {
    MediaFormat mediaFormat = mediaFormat(864, 480, 0, 0, 853, 479);
    renderFrame(mediaFormat);
    renderFrame(mediaFormat);
    renderFrame(mediaFormat);
    idleMainLooper();

    verify(mockCallbacks).onTextureCropChanged(864, 480, 0, 0, 854, 480);
    verifyNoMoreInteractions(mockCallbacks);
  }

  @Test
  public void doesNotReportUnchangedCropForNewOutputFormat() {
    renderFrame(mediaFormat(864, 480, 0, 0, 853, 479));
    renderFrame(mediaFormat(864, 480, 0, 0, 853, 479));
    idleMainLooper();

    verify(mockCallbacks).onTextureCropChanged(864, 480, 0, 0, 854, 480);
    verifyNoMoreInteractions(mockCallbacks);
  }

  @Test
  public void reportsCropChangesWhenRenditionChanges() {
    renderFrame(mediaFormat(864, 480, 0, 0, 853, 479));
    renderFrame(mediaFormat(1280, 720, 0, 0, 1279, 719));
    idleMainLooper();

    verify(mockCallbacks).onTextureCropChanged(864, 480, 0, 0, 854, 480);
    verify(mockCallbacks).onTextureCropChanged(1280, 720, 0, 0, 1280, 720);
  }

  @Test
  public void ignoresFramesWithoutMediaFormat() {
    renderFrame(null);
    idleMainLooper();

    verifyNoInteractions(mockCallbacks);
  }

  @Test
  public void doesNotReportAfterRelease() {
    renderFrame(mediaFormat(864, 480, 0, 0, 853, 479));
    reporter.release();
    idleMainLooper();

    verify(mockCallbacks, never())
        .onTextureCropChanged(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
  }
}
