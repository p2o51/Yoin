import 'package:flutter/material.dart';

/// [showModalBottomSheet] for the sheets that stand on `surfaceContainer` (the queue, the devices, Share…).
///
/// The surface is the theme's at every moment, not the colour of when the sheet opened: the app's colours follow the
/// playing cover, and a song that changes under an open sheet used to leave the old colour behind the new rows. A sheet
/// on `surfaceContainerLow`, Material's own, needs only leave showModalBottomSheet's backgroundColor out.
Future<T?> showSurfaceContainerSheet<T>({
  required BuildContext context,
  required WidgetBuilder builder,
  BoxConstraints? constraints,
  bool useSafeArea = false,
  bool showDragHandle = true,
}) {
  final navigator = Navigator.of(context);
  final localizations = MaterialLocalizations.of(context);
  return navigator.push(
    _SurfaceContainerSheetRoute<T>(
      builder: builder,
      capturedThemes: InheritedTheme.capture(from: context, to: navigator.context),
      isScrollControlled: true,
      barrierLabel: localizations.scrimLabel,
      barrierOnTapHint: localizations.scrimOnTapHint(localizations.bottomSheetLabel),
      constraints: constraints,
      modalBarrierColor: Theme.of(context).bottomSheetTheme.modalBarrierColor,
      showDragHandle: showDragHandle,
      useSafeArea: useSafeArea,
    ),
  );
}

class _SurfaceContainerSheetRoute<T> extends ModalBottomSheetRoute<T> {
  _SurfaceContainerSheetRoute({
    required super.builder,
    required super.isScrollControlled,
    super.capturedThemes,
    super.barrierLabel,
    super.barrierOnTapHint,
    super.constraints,
    super.modalBarrierColor,
    super.showDragHandle,
    super.useSafeArea,
  });

  @override
  Widget buildPage(BuildContext context, Animation<double> animation, Animation<double> secondaryAnimation) {
    final page = super.buildPage(context, animation, secondaryAnimation);
    return Builder(
      builder: (context) {
        final theme = Theme.of(context);
        return Theme(
          data: theme.copyWith(
            bottomSheetTheme: theme.bottomSheetTheme.copyWith(backgroundColor: theme.colorScheme.surfaceContainer),
          ),
          child: page,
        );
      },
    );
  }
}
