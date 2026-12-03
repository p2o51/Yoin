import 'package:flutter/widgets.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../home/home_edit.dart';
import '../memories/memories_reveal_scope.dart';
import 'shell_state.dart';
import 'yoin_section.dart';

/// Takes the shell to Library, the way the Go to Library key does: the pages
/// pushed over the shell give way, Home leaves edit mode, Memories closes.
/// The bar's pill with nothing playing lands here too (Android
/// openNowPlayingFromShell, owner 2026-12-02: no empty "Nothing playing"
/// page; Library is where something can be picked).
void openLibraryFromShell(WidgetRef ref, {GlobalKey<NavigatorState>? navigator}) {
  (navigator ?? appNavigatorKey).currentState?.popUntil((route) => route.isFirst);
  ref.read(homeEditProvider.notifier).exit();
  ref.read(shellSectionProvider.notifier).select(YoinSection.library);
  final reveal = ref.read(memoriesRevealHandleProvider).controller;
  if (reveal != null && reveal.ownsBack) reveal.close();
}
