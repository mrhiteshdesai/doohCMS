/** Normalize tags from API (array, JSON string, or comma-separated). */
export function normalizeTags(raw: unknown): string[] {
  if (!raw) return [];
  if (Array.isArray(raw)) return raw.map(String).filter(Boolean);
  if (typeof raw !== 'string') return [];
  const trimmed = raw.trim();
  if (!trimmed) return [];
  try {
    const parsed = JSON.parse(trimmed);
    if (Array.isArray(parsed)) return parsed.map(String).filter(Boolean);
    if (typeof parsed === 'string') {
      return parsed.split(',').map((t) => t.trim()).filter(Boolean);
    }
  } catch {
    // legacy plain string
  }
  return trimmed.split(',').map((t) => t.trim()).filter(Boolean);
}
