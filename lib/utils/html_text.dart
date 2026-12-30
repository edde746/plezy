final RegExp _htmlLineBreak = RegExp(r'<br\s*/?>', caseSensitive: false);
final RegExp _htmlTag = RegExp(r'<[^>]+>');

/// Convert the HTML line-break tags used by media metadata into newlines.
///
/// This narrow form is safe to apply to already-normalized display text: a
/// second pass only sees text without `<br>` tags and leaves it unchanged.
String? htmlLineBreaksToNewlines(String? value) => value?.replaceAll(_htmlLineBreak, '\n');

/// Convert a metadata provider's small HTML subset into plain display text.
///
/// Providers use inline tags around descriptions and `<br>` variants for line
/// breaks. Decode entities only after removing tags so an escaped comparison
/// such as `&lt;` survives as a literal angle bracket.
String? htmlToPlainText(String? value) {
  if (value == null || value.isEmpty) return null;
  final plain = htmlLineBreaksToNewlines(value)!
      .replaceAll(_htmlTag, '')
      .replaceAll('&nbsp;', ' ')
      .replaceAll('&amp;', '&')
      .replaceAll('&lt;', '<')
      .replaceAll('&gt;', '>')
      .replaceAll('&quot;', '"')
      .replaceAll('&#39;', "'")
      .replaceAll('&apos;', "'")
      .trim();
  return plain.isEmpty ? null : plain;
}
