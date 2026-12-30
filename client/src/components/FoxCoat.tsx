// Recolor the saturated orange fur while preserving cheeks, eyes and outlines.
export function FoxCoat({ color }: { color: string }) {
  return (
    <svg width="0" height="0" aria-hidden="true" style={{ position: 'absolute' }}>
      <filter id="trozi-coat" colorInterpolationFilters="sRGB">
        <feColorMatrix values="0 0 0 0 0  0 0 0 0 0  0 0 0 0 0  2.65 0 -2.65 0 -1.12" result="fur" />
        <feFlood floodColor={color} />
        <feComposite in2="fur" operator="in" />
        <feComposite in2="SourceGraphic" operator="atop" />
      </filter>
    </svg>
  );
}
