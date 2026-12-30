// Keep coordinate validation independent of the interactive map and its CSS.
export const VIETNAM_BOUNDS: [[number, number], [number, number]] = [[8.18, 102.14], [23.39, 109.47]];

export function isInVietnam(lat: number, lng: number) {
  const [[south, west], [north, east]] = VIETNAM_BOUNDS;
  return Number.isFinite(lat) && Number.isFinite(lng)
    && lat >= south && lat <= north && lng >= west && lng <= east;
}
