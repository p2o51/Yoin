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
import '../../data/tidecode/tide_code_providers.dart';
import '../../platform/inbox/inbox_host.dart';
import '../../playback/playback_controller.dart';
import '../share_receipt.dart';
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
void showImagesKept(ProviderContainer container, BuildContext context, ImagesKept result) {
  final s = InboxImageStrings.of(context);
  final controller = container.read(playbackControllerProvider.notifier);
  if (result.kept.isNotEmpty) {
    controller.showMessage('${s.imagesKept(result.kept.length)} · ${s.keptBody}');
  } else if (result.notImages > 0 && result.failed == 0) {
    controller.showMessage('${s.notImage} · ${s.notImageBody}');
  } else if (result.failed > 0 || result.notImages > 0) {
    controller.showMessage(s.keptFailed);
  }
}

/// Keeps [files] and shows how it went: one picture alone with a tide code (a share card's) is its song's link, kept as
/// if it had been pasted, with that receipt ([onLink] just before); everything else is kept as pictures. A [context]
/// gone meanwhile takes the receipt with it, never what was given.
Future<void> takeInboxImages(
  ProviderContainer container,
  BuildContext context,
  List<Map<Object?, Object?>> files, {
  required InboxOrigin origin,
  String? appName,
  VoidCallback? onLink,
}) async {
  final images = container.read(inboxImagesProvider);
  final alone = files.length == 1 ? ImageIntake.fromMap(files.single) : null;
  if (alone != null && alone.status == ImageIntake.kept) {
    final item = await container.read(tidePictureItemProvider)(alone.path!);
    if (item != null) {
      unawaited(images.discard(alone.path!));
      if (context.mounted) {
        onLink?.call();
        await showShareToInboxSheet(context, container, item.url, known: item.metadata);
      } else {
        container.read(shareToInboxProvider).share(item.url, known: item.metadata);
      }
      return;
    }
  }
  final result = await keepInboxImages(images, files, origin: origin, appName: appName);
  if (context.mounted) showImagesKept(container, context, result);
}

/// The drop area's 选图片: the system photo picker, each picture kept, the receipt shown.
Future<void> pickInboxImages(ProviderContainer container, BuildContext context) async {
  final picked = await container.read(inboxHostProvider).pickImages(max: InboxImages.maxPerShare);
  if (picked.isEmpty) return;
  // They are kept without the context too.
  // ignore: use_build_context_synchronously
  await takeInboxImages(container, context, picked, origin: InboxOrigin.picked);
}
