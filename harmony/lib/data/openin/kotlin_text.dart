/// Kotlin's string helpers as :shared's open-in parsers use them, so the Dart
/// port reads text exactly as the Kotlin does (the golden vectors hold it):
/// Kotlin's `trim` / `isBlank` take Java's whitespace plus space separators,
/// which isn't Dart's `trim` set (Dart also trims U+0085 and U+FEFF, and
/// keeps U+001C–U+001F).
library;

/// `Char.isWhitespace()`: Java's `isWhitespace || isSpaceChar`.
bool ktIsWhitespace(int c) =>
    (c >= 0x09 && c <= 0x0D) ||
    (c >= 0x1C && c <= 0x20) ||
    c == 0xA0 ||
    c == 0x1680 ||
    (c >= 0x2000 && c <= 0x200A) ||
    c == 0x2028 ||
    c == 0x2029 ||
    c == 0x202F ||
    c == 0x205F ||
    c == 0x3000;

String ktTrim(String s) {
  var start = 0;
  var end = s.length;
  while (start < end && ktIsWhitespace(s.codeUnitAt(start))) {
    start++;
  }
  while (end > start && ktIsWhitespace(s.codeUnitAt(end - 1))) {
    end--;
  }
  return start == 0 && end == s.length ? s : s.substring(start, end);
}

bool ktIsBlank(String s) {
  for (var i = 0; i < s.length; i++) {
    if (!ktIsWhitespace(s.codeUnitAt(i))) return false;
  }
  return true;
}

bool ktIsNotBlank(String? s) => s != null && !ktIsBlank(s);

/// `trimEnd(*chars)`: drops trailing characters found in [chars].
String ktTrimEnd(String s, String chars) {
  var end = s.length;
  while (end > 0 && chars.contains(s[end - 1])) {
    end--;
  }
  return s.substring(0, end);
}

String ktTrimEndChars(String s, String char) => ktTrimEnd(s, char);

bool ktStartsWithIgnoreCase(String s, String prefix) =>
    s.length >= prefix.length && s.substring(0, prefix.length).toLowerCase() == prefix.toLowerCase();

bool ktEndsWithIgnoreCase(String s, String suffix) =>
    s.length >= suffix.length && s.substring(s.length - suffix.length).toLowerCase() == suffix.toLowerCase();

/// `String?.equals(other, ignoreCase = true)`: null equals nothing.
bool ktEqualsIgnoreCase(String? a, String b) => a != null && a.length == b.length && a.toLowerCase() == b.toLowerCase();

/// `substringBefore(delimiter)`: the whole string when it has none.
String ktSubstringBefore(String s, String delimiter) {
  final i = s.indexOf(delimiter);
  return i < 0 ? s : s.substring(0, i);
}

/// `substringAfter(delimiter, missing)`.
String ktSubstringAfter(String s, String delimiter, {String? missing}) {
  final i = s.indexOf(delimiter);
  return i < 0 ? (missing ?? s) : s.substring(i + delimiter.length);
}

String ktRemovePrefix(String s, String prefix) => s.startsWith(prefix) ? s.substring(prefix.length) : s;

String ktRemoveSuffix(String s, String suffix) => s.endsWith(suffix) ? s.substring(0, s.length - suffix.length) : s;
