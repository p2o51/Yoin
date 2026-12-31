/// Pictures into the Inbox from the UI (YOI-97): the share target's and the
/// drop area's 选图片. The platform has copied each one in already; here each
/// is kept as an image entry and a quiet receipt says how it went.
library;

import 'dart:async';

import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../data/inbox/image/inbox_images.dart';
import '../../data/inbox/inbox_models.dart';
import '../../data/inbox/inbox_providers.dart';
import '../../platform/inbox/inbox_host.dart';
import '../../playback/playback_controller.dart';
import 'inbox_image_strings.dart';

/// Whether a shared file's map (OpenInHost.sharedFiles) is a picture's.
bool isSharedImage(Map<Object?, Object?> file) => file['kind'] == 'image';

/// What keeping some pictures came to.
final class ImagesKept {
  const ImagesKept(this.kept, this.notImages, this.failed);

  final List<ImageKept> kept;
  final int notImages;
  final int failed;
}

/// Keeps [files] (the platform's intake maps, at most [InboxImages.maxPerShare]) as one image entry, or with the entry [into]'s.
Future<ImagesKept> keepInboxImages(
  InboxImages images,
  List<Map<Object?, Object?>> files, {
  required InboxOrigin origin,
  String? appName,
  String? into,
}) async {
  final kept = <ImageKept>[];
  var notImages = 0;
  var failed = 0;
  final intakes = [for (final file in files.take(InboxImages.maxPerShare)) ImageIntake.fromMap(file)];
  for (final one in await images.keepTogether(intakes, origin: origin, appName: appName, into: into)) {
    switch (one) {
      case final ImageKept k:
        kept.add(k);
      case ImageNotImage():
        notImages++;
      case ImageTooLarge() || ImageNotKept():
        failed++;
    }
  }
  return ImagesKept(kept, notImages, failed);
}

/// The receipt, as a snackbar over the app: 收进了 n 张图片, else why not.
void showImagesKept(WidgetRef ref, BuildContext context, ImagesKept result) {
  final s = InboxImageStrings.of(context);
  final controller = ref.read(playbackControllerProvider.notifier);
  if (result.kept.isNotEmpty) {
    controller.showMessage('${s.imagesKept(result.kept.length)} · ${s.keptBody}');
  } else if (result.notImages > 0 && result.failed == 0) {
    controller.showMessage('${s.notImage} · ${s.notImageBody}');
  } else if (result.failed > 0 || result.notImages > 0) {
    controller.showMessage(s.keptFailed);
  }
}

/// The drop area's 选图片: the system photo picker, each picture kept, the receipt shown.
Future<void> pickInboxImages(WidgetRef ref, BuildContext context) async {
  final host = ref.read(inboxHostProvider);
  final images = ref.read(inboxImagesProvider);
  final picked = await host.pickImages(max: InboxImages.maxPerShare);
  if (picked.isEmpty) return;
  final result = await keepInboxImages(images, picked, origin: InboxOrigin.picked);
  if (!context.mounted) return;
  showImagesKept(ref, context, result);
}
