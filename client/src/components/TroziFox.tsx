import { useEffect, useLayoutEffect, useRef, useState, type KeyboardEvent, type PointerEvent } from 'react';
import { ArrowRight, House, X } from 'lucide-react';
import { coats, useMascotPreferences, type Position } from '../apis/mascot';
import { FoxCoat } from './FoxCoat';
import { Mascot } from 'page-mascot';
import './TroziFox.css';

const messages = [
  'Hôm nay đi xem phòng nhé? Biết đâu gặp đúng căn bạn mê!',
  'Ở gần trường một chút là sáng mai được ngủ thêm rồi đó!',
  'Kéo mình đến chỗ bạn thích nhé. Bấm hình ngôi nhà để mình về!',
  'Xem phòng nhớ mở thử vòi sen xem nước có mạnh không nha!',
  'Ưng phòng nào thì bấm trái tim để lưu lại nhé!',
  'Nhớ hỏi cả tiền điện, nước và phí gửi xe mỗi tháng nha!',
  'Ghé lại lúc tối xem đường về có đủ sáng không nhé!',
];

const clamp = (value: number) => Math.min(1, Math.max(0, value));

// Store fractions of the available travel so the fox stays on screen after a resize.
const edge = 8;
const topInset = 68;
function positionAt(x: number, y: number, box: DOMRect): Position {
  const width = document.documentElement.clientWidth - box.width - 2 * edge;
  const height = window.innerHeight - box.height - topInset - edge;
  return { x: clamp((x - edge) / Math.max(1, width)), y: clamp((y - topInset) / Math.max(1, height)) };
}

export function TroziFox({ cmsPreview }: { cmsPreview: boolean }) {
  const { userId, query, save } = useMascotPreferences(cmsPreview);
  const [guestPoint, setGuestPoint] = useState<Position | null>(null);
  const [preview, setPreview] = useState<Position | null>(null);
  const savedPoint = save.isPending && 'position' in save.variables
    ? save.variables.position : query.data?.position;
  const point = preview ?? (userId ? savedPoint : guestPoint);
  const coat = coats[query.data?.color ?? 'mint'] ?? coats.mint;
  const [message, setMessage] = useState(-1);
  const [open, setOpen] = useState(false);
  const actor = useRef<HTMLDivElement>(null);
  const bubble = useRef<HTMLDivElement>(null);
  const drag = useRef<{ id: number; x: number; y: number; box: DOMRect } | null>(null);
  const skipNativeClick = useRef(false);

  function place(position: Position | null) {
    if (userId) save.mutate({ position });
    else setGuestPoint(position);
  }

  useLayoutEffect(() => {
    const fox = actor.current!;
    const button = fox.querySelector('button')!;
    button.setAttribute('aria-label', 'Trò chuyện với cáo Trozi');
    button.setAttribute('aria-expanded', String(open));
    button.setAttribute('aria-description', 'Dùng các phím mũi tên để di chuyển và phím Home để về chỗ cũ.');
    const panel = bubble.current;
    if (!panel) return;

    const align = () => {
      const box = fox.getBoundingClientRect();
      const center = box.left + box.width / 2;
      const width = document.documentElement.clientWidth;
      const height = panel.offsetHeight;
      const left = Math.max(edge, Math.min(center - panel.offsetWidth / 2, width - panel.offsetWidth - edge));
      const above = box.top - topInset;
      const below = window.innerHeight - box.bottom;
      // Keep the search form free when the fox is beside the intro on narrow screens.
      const beside = ((!point && width <= 600) || above < height + 7) && box.left > panel.offsetWidth + edge;
      const side = beside ? 'left' : above < height + 7 && below > above ? 'below' : 'above';
      const y = Math.max(topInset, Math.min(box.top + box.height * 0.72 - height, window.innerHeight - height - edge));
      panel.dataset.side = side;
      panel.style.left = (beside ? -panel.offsetWidth : left - box.left) + 'px';
      panel.style.top = (beside ? y - box.top : side === 'below' ? box.height + 7 : -height - 7) + 'px';
      panel.style.setProperty('--tail', (beside ? box.top + box.height * 0.46 - y : center - left) + 'px');
    };

    align();
    const observer = new ResizeObserver(align);
    observer.observe(panel);
    observer.observe(fox);
    window.addEventListener('resize', align);
    return () => {
      observer.disconnect();
      window.removeEventListener('resize', align);
    };
  }, [open, point]);

  useEffect(() => {
    if (!open) return;
    function outside(event: Event) {
      if (!actor.current?.contains(event.target as Node)) setOpen(false);
    }
    function escape(event: globalThis.KeyboardEvent) {
      if (event.key === 'Escape') {
        setOpen(false);
        actor.current?.querySelector('button')?.focus({ preventScroll: true });
      }
    }
    const close = () => setOpen(false);
    document.addEventListener('pointerdown', outside);
    document.addEventListener('focusin', outside);
    document.addEventListener('keydown', escape);
    window.addEventListener('scroll', close);
    return () => {
      document.removeEventListener('pointerdown', outside);
      document.removeEventListener('focusin', outside);
      document.removeEventListener('keydown', escape);
      window.removeEventListener('scroll', close);
    };
  }, [open]);

  function speak() {
    setMessage(previous => (previous + 1) % messages.length);
    setOpen(true);
  }

  function start(event: PointerEvent<HTMLDivElement>) {
    if (!event.isPrimary || event.button !== 0) return;
    const button = event.currentTarget.querySelector('button')!;
    button.setPointerCapture(event.pointerId);
    drag.current = { id: event.pointerId, x: event.clientX, y: event.clientY, box: button.getBoundingClientRect() };
    skipNativeClick.current = false;
  }

  function move(event: PointerEvent<HTMLDivElement>) {
    const origin = drag.current;
    if (!origin || origin.id !== event.pointerId) return;
    const dx = event.clientX - origin.x;
    const dy = event.clientY - origin.y;
    if (!skipNativeClick.current && Math.hypot(dx, dy) < 6) return;
    skipNativeClick.current = true;
    setOpen(false);
    setPreview(positionAt(origin.box.left + dx, origin.box.top + dy, origin.box));
  }

  function finish(event: PointerEvent<HTMLDivElement>) {
    const origin = drag.current;
    if (origin?.id !== event.pointerId) return;
    drag.current = null;
    if (event.type === 'pointerup' && skipNativeClick.current) {
      const { box, x, y } = origin;
      place(positionAt(box.left + event.clientX - x, box.top + event.clientY - y, box));
    } else if (event.type === 'pointerup' && event.pointerType === 'touch') {
      // Browsers may omit the click for a tap right after a drag. Activate once on release.
      skipNativeClick.current = true;
      event.currentTarget.querySelector('button')?.click();
    }
    setPreview(null);
  }

  function reset() {
    place(null);
    setOpen(false);
    actor.current?.querySelector('button')?.focus({ preventScroll: true });
  }

  function keyMove(event: KeyboardEvent) {
    if (event.key === 'Home') {
      event.preventDefault();
      reset();
      return;
    }
    const dx = event.key === 'ArrowLeft' ? -24 : event.key === 'ArrowRight' ? 24 : 0;
    const dy = event.key === 'ArrowUp' ? -24 : event.key === 'ArrowDown' ? 24 : 0;
    if (!dx && !dy) return;
    event.preventDefault();
    const box = actor.current!.getBoundingClientRect();
    setOpen(false);
    place(positionAt(box.left + dx, box.top + dy, box));
  }

  return (
    <div className="hero-mascot">
      <FoxCoat color={coat.color} />
      <div ref={actor} className={'fox-actor' + (point ? ' floating' : '')}
        style={point ? {
          left: `calc(${edge}px + (100% - var(--mascot-size) - ${edge * 2}px) * ${point.x})`,
          top: `calc(${topInset}px + (100% - var(--mascot-size) - ${topInset + edge}px) * ${point.y})`,
        } : undefined}>
        <div className="fox-grip" title="Bấm để trò chuyện · Kéo để di chuyển"
          onPointerDown={start} onPointerMove={move} onPointerUp={finish}
          onPointerCancel={finish} onLostPointerCapture={finish} onKeyDown={keyMove}
          onClickCapture={event => {
            if (event.detail && skipNativeClick.current) event.stopPropagation();
            else speak();
          }}>
          <Mascot className="page-mascot" size={160} label="Trozi"
            directions="/mascots/fox-directions.webp" reactions="/mascots/fox-reactions.webp" />
        </div>
        {open && <div className="fox-speech" ref={bubble} role="group" aria-label="Cáo Trozi">
          <div className="fox-heading">
            Cáo Trozi
            <button type="button" aria-label="Đóng lời nhắn" onClick={() => setOpen(false)}><X size={17} /></button>
          </div>
          <p aria-live="polite">{messages[message]}</p>
          <div className="fox-tools">
            {point && <button type="button" aria-label="Đưa cáo về chỗ cũ" title="Đưa cáo về chỗ cũ" onClick={reset}>
              <House size={17} />
            </button>}
            <button className="fox-next" type="button" onClick={speak}>Nói tiếp <ArrowRight size={14} /></button>
          </div>
        </div>}
      </div>
    </div>
  );
}
