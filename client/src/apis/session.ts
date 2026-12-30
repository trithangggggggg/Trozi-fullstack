// Each tab keeps the identity it loaded until the app has rechecked a different session.
let token = localStorage.getItem('accessToken');
let generation = 0;
export const currentToken = () => token;
export const sessionGeneration = () => generation;

function clearLegacyProfile() {
  localStorage.removeItem('refreshToken');
  localStorage.removeItem('user');
}

export function setSession(next: string | null) {
  generation++;
  token = next;
  clearLegacyProfile();
  if (next) localStorage.setItem('accessToken', next);
  else localStorage.removeItem('accessToken');
}

export function renewSession(next: string) {
  token = next;
  localStorage.setItem('accessToken', next);
  window.dispatchEvent(new Event('trozi:session-renewed'));
}

export function watchSession(onChange: () => void) {
  clearLegacyProfile();
  const check = () => {
    if (localStorage.getItem('accessToken') !== token) onChange();
  };
  const changed = (event: StorageEvent) => {
    if (event.key === null || event.key === 'accessToken') check();
  };
  window.addEventListener('storage', changed);
  window.addEventListener('pageshow', check);
  check();
  return () => {
    window.removeEventListener('storage', changed);
    window.removeEventListener('pageshow', check);
  };
}
