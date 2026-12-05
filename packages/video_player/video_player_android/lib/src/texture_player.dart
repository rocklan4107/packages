// Copyright 2013 The Flutter Authors
// Use of this source code is governed by a BSD-style license that can be
// found in the LICENSE file.

import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';

/// The visible region of a video decoder's output buffer.
///
/// Video decoders commonly pad their output buffers to a hardware alignment
/// (for example an 854x480 picture decoded into an 864x480 buffer). When the
/// texture contains the whole padded buffer, only this region should be shown.
@immutable
class TextureCrop {
  /// Creates a new [TextureCrop].
  const TextureCrop({
    required this.bufferWidth,
    required this.bufferHeight,
    required this.left,
    required this.top,
    required this.width,
    required this.height,
  });

  /// The width of the decoder's output buffer, in pixels.
  final int bufferWidth;

  /// The height of the decoder's output buffer, in pixels.
  final int bufferHeight;

  /// The left edge of the visible region, in buffer pixels.
  final int left;

  /// The top edge of the visible region, in buffer pixels.
  final int top;

  /// The width of the visible region, in pixels.
  final int width;

  /// The height of the visible region, in pixels.
  final int height;

  /// Whether this crop can be applied: it has a non-empty visible region that
  /// fits inside the buffer.
  bool get isValid =>
      width > 0 &&
      height > 0 &&
      left >= 0 &&
      top >= 0 &&
      left + width <= bufferWidth &&
      top + height <= bufferHeight;

  /// Whether the visible region is the whole buffer, so nothing is cropped.
  bool get isFullBuffer => left == 0 && top == 0 && width == bufferWidth && height == bufferHeight;

  @override
  bool operator ==(Object other) {
    return other is TextureCrop &&
        other.bufferWidth == bufferWidth &&
        other.bufferHeight == bufferHeight &&
        other.left == left &&
        other.top == top &&
        other.width == width &&
        other.height == height;
  }

  @override
  int get hashCode => Object.hash(bufferWidth, bufferHeight, left, top, width, height);

  @override
  String toString() =>
      'TextureCrop(buffer: ${bufferWidth}x$bufferHeight, '
      'visible: ${width}x$height at ($left, $top))';
}

/// A widget that displays a video player's texture.
///
/// When [crop] describes a visible region smaller than the texture's buffer,
/// the texture is scaled and clipped so that only the visible region fills
/// this widget's box. Otherwise the whole texture fills it.
class TexturePlayer extends StatelessWidget {
  /// Creates a new instance of [TexturePlayer].
  const TexturePlayer({super.key, required this.textureId, required this.crop});

  /// The ID of the texture to display.
  final int textureId;

  /// The visible region of the texture, or null if it is not known.
  final ValueListenable<TextureCrop?> crop;

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<TextureCrop?>(
      valueListenable: crop,
      builder: (BuildContext context, TextureCrop? crop, Widget? texture) {
        final TextureCrop? effectiveCrop = crop != null && crop.isValid && !crop.isFullBuffer
            ? crop
            : null;
        // The widget tree is the same with and without a crop so that the
        // texture is not remounted when the crop changes. Without a crop the
        // layout passes the constraints through and nothing is clipped.
        return ClipRect(
          clipBehavior: effectiveCrop == null ? Clip.none : Clip.hardEdge,
          child: CustomSingleChildLayout(
            delegate: _TextureCropLayoutDelegate(effectiveCrop),
            child: texture,
          ),
        );
      },
      child: Texture(textureId: textureId),
    );
  }
}

/// Sizes and positions the texture so that the crop's visible region exactly
/// fills the box.
class _TextureCropLayoutDelegate extends SingleChildLayoutDelegate {
  const _TextureCropLayoutDelegate(this.crop);

  final TextureCrop? crop;

  @override
  BoxConstraints getConstraintsForChild(BoxConstraints constraints) {
    final TextureCrop? crop = this.crop;
    if (crop == null) {
      return constraints;
    }
    final Size size = constraints.biggest;
    return BoxConstraints.tight(
      Size(
        size.width * crop.bufferWidth / crop.width,
        size.height * crop.bufferHeight / crop.height,
      ),
    );
  }

  @override
  Offset getPositionForChild(Size size, Size childSize) {
    final TextureCrop? crop = this.crop;
    if (crop == null) {
      return Offset.zero;
    }
    return Offset(-size.width * crop.left / crop.width, -size.height * crop.top / crop.height);
  }

  @override
  bool shouldRelayout(_TextureCropLayoutDelegate oldDelegate) => oldDelegate.crop != crop;
}
