/// The desktop shell's one search (YOI-93; desktopApp TitleRow.kt SearchBox and Route.Search): the title
/// row's field is where typing happens; focusing it (a click, Ctrl+K) brings the results up in the stage
/// right under it ([openDesktopLibrarySearch]), never Library's own pill or the touch shell's morph. Esc
/// in the field closes the search; so does a press outside the field and the results while nothing is
/// typed. Typing searches as Library's search does (the same [librarySearchProvider]).
library;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:yoin_symbols/yoin_symbols.dart';

import '../library/library_search.dart';
import '../library/library_search_view.dart' show LibrarySearchFieldLoader;
import '../theme/tokens.dart';
import 'desktop_strings.dart';

/// The tap group the title row's field shares with the search page: a press on either is not "outside".
const Object desktopSearchTapGroup = #yoinDesktopSearch;

/// The mounted desktop shell's search, for the ways in that only hold a container (Ctrl+K's shortcut
/// layer, Open in Yoin): null while the touch shell shows.
abstract final class DesktopSearch {
  static void Function({bool focusField})? _open;

  /// Registered by the shell host while it is up.
  static void register(void Function({bool focusField}) open) => _open = open;

  static void unregister(void Function({bool focusField}) open) {
    if (_open == open) _open = null;
  }

  /// Opens the desktop shell's search (the field takes the keyboard unless [focusField] is false). False
  /// when there is no desktop shell: the caller opens the touch shell's search.
  static bool open({bool focusField = true}) {
    final open = _open;
    if (open == null) return false;
    open(focusField: focusField);
    return true;
  }
}

/// The title row's search field (Android/Mac SearchBox): a stadium with the glyph, the text and, at rest,
/// the Ctrl K key caps. Focus brings the results up ([onOpen]); Esc closes them ([onClose]).
class DesktopSearchField extends ConsumerStatefulWidget {
  const DesktopSearchField({
    super.key,
    required this.width,
    required this.focusNode,
    required this.onOpen,
    required this.onClose,
  });

  final double width;
  final FocusNode focusNode;

  /// The search page up (idempotent).
  final VoidCallback onOpen;

  /// The search page gone, its query with it.
  final VoidCallback onClose;

  @override
  ConsumerState<DesktopSearchField> createState() => _DesktopSearchFieldState();
}

class _DesktopSearchFieldState extends ConsumerState<DesktopSearchField> {
  late final TextEditingController _text = TextEditingController(text: ref.read(librarySearchProvider).query);

  @override
  void initState() {
    super.initState();
    widget.focusNode.addListener(_onFocus);
  }

  @override
  void didUpdateWidget(DesktopSearchField oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.focusNode != widget.focusNode) {
      oldWidget.focusNode.removeListener(_onFocus);
      widget.focusNode.addListener(_onFocus);
    }
  }

  @override
  void dispose() {
    widget.focusNode.removeListener(_onFocus);
    _text.dispose();
    super.dispose();
  }

  void _onFocus() {
    if (mounted) setState(() {});
    if (widget.focusNode.hasFocus) widget.onOpen();
  }

  void _changed(String query) {
    widget.onOpen();
    ref.read(librarySearchProvider.notifier).search(query);
  }

  void _close() {
    widget.onClose();
    widget.focusNode.unfocus();
  }

  /// A press outside the field and the results: with nothing typed the search goes; with a query its
  /// results stay (the field only lets go of the keyboard), as the Mac's search page does.
  void _tapOutside(PointerDownEvent event) {
    if (!widget.focusNode.hasFocus) return;
    if (_text.text.trim().isEmpty) {
      _close();
    } else {
      widget.focusNode.unfocus();
    }
  }

  @override
  Widget build(BuildContext context) {
    // The query lives with the search: a closed search (cleared), a music link turned into words, an Open
    // in Yoin search — the field shows what is being searched.
    ref.listen(librarySearchProvider.select((s) => s.query), (_, query) {
      if (_text.text == query) return;
      _text.value = TextEditingValue(
        text: query,
        selection: TextSelection.collapsed(offset: query.length),
      );
    });
    ref.listen(librarySearchProvider.select((s) => s.linkRewrite), (previous, rewrite) {
      if (rewrite != null && rewrite.serial != previous?.serial) widget.focusNode.unfocus();
    });
    // Null: nothing typed, so no room for it.
    final searching = ref.watch(librarySearchProvider.select((s) => s.query.trim().isEmpty ? null : s.isSearching));
    final strings = DesktopStrings.of(context);
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    final focused = widget.focusNode.hasFocus;
    final style = theme.textTheme.bodyMedium!;
    return SizedBox(
      width: widget.width,
      height: DesktopShellTokens.toolSize,
      child: Material(
        color: focused ? colors.surfaceContainerHighest : Color.lerp(colors.surfaceContainerHigh, colors.primary, 0.08),
        shape: const StadiumBorder(),
        clipBehavior: Clip.antiAlias,
        child: MouseRegion(
          cursor: SystemMouseCursors.text,
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            // A click anywhere on the stadium puts the caret in the field.
            onTap: widget.focusNode.requestFocus,
            child: Padding(
              padding: const EdgeInsetsDirectional.only(
                start: DesktopShellTokens.searchStartPadding,
                end: DesktopShellTokens.searchEndPadding,
              ),
              child: Row(
                children: [
                  Icon(YoinSymbols.search, size: DesktopShellTokens.searchIcon, color: colors.onSurfaceVariant),
                  const SizedBox(width: DesktopShellTokens.searchIconGap),
                  Expanded(
                    child: CallbackShortcuts(
                      bindings: {const SingleActivator(LogicalKeyboardKey.escape): _close},
                      child: TextField(
                        key: const ValueKey('desktop-search-field'),
                        controller: _text,
                        focusNode: widget.focusNode,
                        groupId: desktopSearchTapGroup,
                        onTapOutside: _tapOutside,
                        textInputAction: TextInputAction.search,
                        maxLines: 1,
                        style: style.copyWith(color: colors.onSurface),
                        onChanged: _changed,
                        onSubmitted: (query) {
                          ref.read(librarySearchProvider.notifier).submit(query);
                          widget.focusNode.requestFocus();
                        },
                        decoration: InputDecoration.collapsed(
                          hintText: strings.searchPlaceholder,
                          hintStyle: style.copyWith(color: colors.onSurfaceVariant),
                        ),
                      ),
                    ),
                  ),
                  // The results under it are the last words' until these have theirs: the field says it is asking.
                  if (searching != null) ...[
                    const SizedBox(width: DesktopShellTokens.searchIconGap),
                    LibrarySearchFieldLoader(searching: searching),
                  ],
                  if (!focused && _text.text.isEmpty) ...[
                    const SizedBox(width: DesktopShellTokens.searchIconGap),
                    const DesktopKeyCap('Ctrl'),
                    const SizedBox(width: DesktopShellTokens.keyCapGap),
                    const DesktopKeyCap('K'),
                  ],
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// A key cap (the search field's Ctrl K).
class DesktopKeyCap extends StatelessWidget {
  const DesktopKeyCap(this.text, {super.key});

  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colors = theme.colorScheme;
    return Container(
      height: DesktopShellTokens.keyCap,
      constraints: const BoxConstraints(minWidth: DesktopShellTokens.keyCap),
      padding: const EdgeInsets.symmetric(horizontal: DesktopShellTokens.keyCapPadding),
      decoration: BoxDecoration(
        color: colors.surfaceContainerHighest,
        borderRadius: BorderRadius.circular(DesktopShellTokens.keyCapRadius),
      ),
      alignment: Alignment.center,
      child: Text(text, style: theme.textTheme.labelSmall!.copyWith(color: colors.onSurfaceVariant)),
    );
  }
}
