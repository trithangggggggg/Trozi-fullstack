// Only rewrite product copy. Keep existing links, file paths and contact details intact.
export function troziCopy(value: string) {
  return value.replace(/https?:\/\/\S+|[\w.+-]+@[\w.-]+|\broom[ _-]?match\b(?![./]\w)/gi,
    match => /^room[ _-]?match$/i.test(match) ? 'Trozi' : match);
}

export function migrateStorageKey(key: string) {
  try {
    if (localStorage.getItem(key) !== null) return;
    const previous = key.replace(/^trozi/, 'roommatch');
    const value = localStorage.getItem(previous);
    if (value !== null) {
      localStorage.setItem(key, value);
      localStorage.removeItem(previous);
    }
  } catch { /* Storage can be disabled by the browser. */ }
}
