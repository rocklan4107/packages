// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.
package io.flutter.plugins.videoplayer.texture

import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.annotation.VisibleForTesting
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import io.flutter.plugins.videoplayer.VideoPlayerCallbacks

/**
 * Reports the visible region of the video decoder's output buffers to Dart.
 *
 * Hardware video decoders commonly pad their output buffers up to an alignment that depends on the
 * device (for example an 854x480 picture decoded into an 864x480 buffer, or 720x1280 into
 * 736x1280), and describe the visible region with a crop rectangle. When the surface producer uses
 * the `ImageReader` backend, Flutter samples the whole buffer and ignores the crop rectangle, which
 * squeezes the picture and shows the padding as a smeared or green strip along the right or bottom
 * edge. See https://github.com/flutter/flutter/issues/159955.
 *
 * ExoPlayer does not expose the padded buffer size through its regular API ([Format] and
 * [androidx.media3.common.VideoSize] only report the cropped size), but it passes the decoder's
 * output [MediaFormat], which carries both the buffer size and the crop rectangle, to a
 * [VideoFrameMetadataListener]. This class reads them when the output format changes (including
 * when adaptive streaming switches to a rendition with a different size) and forwards them so that
 * the Dart side can show only the visible region of the texture.
 *
 * It should only be used when the surface producer does not handle crop itself (see
 * [io.flutter.view.TextureRegistry.SurfaceProducer.handlesCropAndRotation]); otherwise the crop
 * would be applied twice.
 */
@OptIn(UnstableApi::class)
internal class VideoFrameCropReporter
@VisibleForTesting
internal constructor(private val events: VideoPlayerCallbacks, private val mainHandler: Handler) :
    VideoFrameMetadataListener {
  constructor(events: VideoPlayerCallbacks) : this(events, Handler(Looper.getMainLooper()))

  /** The buffer size and visible region of a decoded frame, in buffer pixels. */
  @VisibleForTesting
  data class Crop(
      val bufferWidth: Int,
      val bufferHeight: Int,
      val left: Int,
      val top: Int,
      val width: Int,
      val height: Int
  )

  // Only accessed on the playback thread.
  private var lastMediaFormat: MediaFormat? = null
  private var lastCrop: Crop? = null

  // Only accessed on the main thread.
  private var isReleased = false

  override fun onVideoFrameAboutToBeRendered(
      presentationTimeUs: Long,
      releaseTimeNs: Long,
      format: Format,
      mediaFormat: MediaFormat?
  ) {
    // This is called for every rendered frame, but the decoder's output format only changes
    // occasionally, and ExoPlayer passes the same instance until it does.
    if (mediaFormat == null || mediaFormat === lastMediaFormat) {
      return
    }
    lastMediaFormat = mediaFormat

    val crop = cropFromMediaFormat(mediaFormat) ?: return
    if (crop == lastCrop) {
      return
    }
    lastCrop = crop

    // Event callbacks must be invoked on the platform thread.
    mainHandler.post {
      if (!isReleased) {
        events.onTextureCropChanged(
            crop.bufferWidth, crop.bufferHeight, crop.left, crop.top, crop.width, crop.height)
      }
    }
  }

  /**
   * Stops reporting. Must be called on the main thread, after this listener has been removed from
   * the player.
   */
  fun release() {
    isReleased = true
    mainHandler.removeCallbacksAndMessages(null)
  }

  companion object {
    // MediaFormat.KEY_CROP_* constants are only available from API 33, but decoders set these keys
    // on all API levels.
    private const val KEY_CROP_LEFT = "crop-left"
    private const val KEY_CROP_TOP = "crop-top"
    private const val KEY_CROP_RIGHT = "crop-right"
    private const val KEY_CROP_BOTTOM = "crop-bottom"

    /**
     * Returns the buffer size and visible region described by a decoder's output [MediaFormat], or
     * null if the format does not describe the buffer size.
     *
     * If the format has no crop rectangle, or one that does not fit in the buffer, the whole buffer
     * is treated as visible so that nothing is cropped.
     */
    @VisibleForTesting
    fun cropFromMediaFormat(mediaFormat: MediaFormat): Crop? {
      val bufferWidth = mediaFormat.getIntegerOrNull(MediaFormat.KEY_WIDTH) ?: return null
      val bufferHeight = mediaFormat.getIntegerOrNull(MediaFormat.KEY_HEIGHT) ?: return null
      if (bufferWidth <= 0 || bufferHeight <= 0) {
        return null
      }
      val uncropped = Crop(bufferWidth, bufferHeight, 0, 0, bufferWidth, bufferHeight)

      // The crop rectangle's right and bottom edges are inclusive.
      val left = mediaFormat.getIntegerOrNull(KEY_CROP_LEFT) ?: return uncropped
      val top = mediaFormat.getIntegerOrNull(KEY_CROP_TOP) ?: return uncropped
      val right = mediaFormat.getIntegerOrNull(KEY_CROP_RIGHT) ?: return uncropped
      val bottom = mediaFormat.getIntegerOrNull(KEY_CROP_BOTTOM) ?: return uncropped
      if (left < 0 ||
          top < 0 ||
          right < left ||
          bottom < top ||
          right >= bufferWidth ||
          bottom >= bufferHeight) {
        return uncropped
      }
      return Crop(bufferWidth, bufferHeight, left, top, right - left + 1, bottom - top + 1)
    }

    private fun MediaFormat.getIntegerOrNull(key: String): Int? {
      if (!containsKey(key)) {
        return null
      }
      return try {
        getInteger(key)
      } catch (_: ClassCastException) {
        // Some vendors could store a value with an unexpected type; treat it as missing.
        null
      }
    }
  }
}
