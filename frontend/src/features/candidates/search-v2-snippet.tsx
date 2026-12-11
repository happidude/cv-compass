function escape(value: string) {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}
/** Splits text around keywords into React nodes; never builds HTML strings. */
export function highlightParts(text: string, keywords: string[]) {
  const words = keywords
    .flatMap((keyword) => keyword.split(/\s+/))
    .filter((word) => word.length > 0)
    .sort((a, b) => b.length - a.length);
  if (!words.length) return [{ text, hit: false }];
  const pattern = new RegExp(`(${words.map(escape).join("|")})`, "giu");
  return text
    .split(pattern)
    .map((part, index) => ({ text: part, hit: index % 2 === 1 }))
    .filter((part) => part.text !== "");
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
