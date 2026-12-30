import { useEffect, useState } from 'react';

const fallback = '/home/sunlit-room.jpg';

// Leave the current scene visible until the next image is ready, even on a slow connection.
export function HeroScenes({ photos, paused }: { photos: string[]; paused: boolean }) {
  'use memo';
  const [slide, setSlide] = useState(0);
  const [loaded, setLoaded] = useState(1);
  const [ready, setReady] = useState<Set<number>>(() => new Set());
  const [advance, setAdvance] = useState(false);
  const next = (slide + 1) % photos.length;

  useEffect(() => {
    if (paused || photos.length < 2 || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const preload = window.setTimeout(() => setLoaded(count => Math.max(count, next + 1)), 5000);
    const timer = window.setTimeout(() => setAdvance(true), 9000);
    return () => {
      window.clearTimeout(preload);
      window.clearTimeout(timer);
    };
  }, [paused, photos.length, next]);

  useEffect(() => {
    if (advance && !paused && ready.has(next)) {
      setAdvance(false);
      setSlide(next);
    }
  }, [advance, next, paused, ready]);

  return <div className="hero-scenes" aria-hidden="true">
    {photos.slice(0, loaded).map((src, index) => (
      <img key={index} src={src} alt="" fetchPriority={index === 0 ? 'high' : 'low'} decoding="async"
        className={index === slide ? 'visible' : ''}
        onLoad={() => setReady(prev => new Set(prev).add(index))}
        onError={event => {
          const image = event.currentTarget;
          if (!image.src.endsWith(fallback)) image.src = fallback;
        }} />
    ))}
  </div>;
}
