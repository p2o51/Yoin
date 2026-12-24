import 'package:flutter/material.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../../library/library_strings.dart';
import 'spring_cross_fade.dart';

/// A search field's ✕, for the fields in sheets (Library search's Clear): there
/// while [controller] holds words, its place kept, so they don't move as it comes and goes.
class SearchClearButton extends StatelessWidget {
  const SearchClearButton({super.key, required this.controller, this.onCleared});

  static const double extent = 40;
  static const double _icon = 20;

  final TextEditingController controller;

  /// After the field was emptied: it says nothing itself when its text is set for it.
  final VoidCallback? onCleared;

  @override
  Widget build(BuildContext context) => SizedBox.square(
    dimension: extent,
    child: ListenableBuilder(
      listenable: controller,
      builder: (context, _) {
        final typed = controller.text.isNotEmpty;
        return SpringCrossFade(
          childKey: typed,
          child: typed
              ? IconButton(
                  tooltip: LibraryStrings.of(context).cdClearSearch,
                  padding: EdgeInsets.zero,
                  icon: Icon(YoinSymbols.close, size: _icon, color: Theme.of(context).colorScheme.onSurfaceVariant),
                  onPressed: () {
                    controller.clear();
                    onCleared?.call();
                  },
                )
              : const SizedBox.shrink(),
        );
      },
    ),
  );
}
