function foldChar(char: string) {
  const base = char
    .normalize("NFD")
    .replace(/[̀-ͯ]/g, "")
    .replace(/[đĐ]/g, "d")
    .toLowerCase();
  // Keep positions 1:1 with the original text.
  const first = Array.from(base)[0];
  // A lone combining mark folds to nothing or itself: use a placeholder that no keyword can match.
  return !first || /[\u0300-\u036f]/.test(first) ? "\u0000" : first;
}
function fold(text: string) {
  return Array.from(text.normalize("NFC")).map(foldChar);
}
/**
 * Marks accent-insensitive keyword hits. Searches the folded text and slices
 * the original, so output text equals the NFC input. Never builds HTML.
 */
export function highlightParts(text: string, keywords: string[]) {
  const original = Array.from(text.normalize("NFC"));
  const folded = fold(text);
  const words = keywords
    .flatMap((keyword) => keyword.split(/\s+/))
    .map((word) => fold(word).join(""))
    .filter((word) => Array.from(word).length >= 2 && !word.includes("\u0000"));
  const marked = new Array<boolean>(original.length).fill(false);
  const haystack = folded.join("");
  for (const word of new Set(words)) {
    const size = Array.from(word).length;
    for (let at = haystack.indexOf(word); at >= 0; ) {
      // Indexes are code-point based because every folded entry is one code point.
      const start = Array.from(haystack.slice(0, at)).length;
      for (let i = start; i < start + size; i++) marked[i] = true;
      at = haystack.indexOf(word, at + word.length);
    }
  }
  const parts: { text: string; hit: boolean }[] = [];
  original.forEach((char, index) => {
    const last = parts[parts.length - 1];
    if (last && last.hit === marked[index]) last.text += char;
    else parts.push({ text: char, hit: marked[index] });
  });
  return parts;
}
export function Snippet({
  text,
  keywords,
}: {
  text: string;
  keywords: string[];
}) {
  return (
    <>
      {highlightParts(text, keywords).map((part, index) =>
        part.hit ? <mark key={index}>{part.text}</mark> : part.text,
      )}
    </>
  );
}
