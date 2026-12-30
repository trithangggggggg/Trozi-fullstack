import { queryClient } from '../apis/queryClient';
import { roomDetailOptions } from '../apis/roomDetail';
import { BadgeCheck, Heart, MapPin, Maximize2 } from 'lucide-react';
import { Link } from 'react-router-dom';
import { RoomImageSlider } from './RoomImageSlider';
import { useAuth } from '../store/AuthContext';
import { TrustBadge } from './Reputation';

export interface Listing {
  landlordReputationScore?: number;
  landlordVerified?: boolean;
  sampleListing?: boolean;
  createdAt?: string;
  electricityPrice?: number | null;
  waterPrice?: number | null;
  id: number;
  roomName: string;
  address: string;
  area: number;
  price: number;
  images: Array<{ id: number; imageUrl: string; isCover: boolean }>;
}

interface Props {
  room: Listing;
  saved: boolean;
  children?: React.ReactNode;
  onSave: (roomId: number, event: React.MouseEvent) => void;
}

export function ListingCard({ room, saved, onSave, children }: Props) {
  'use memo';
  const { user } = useAuth();
  const locality = room.address?.split(',').map(part => part.trim()).filter(Boolean).slice(-2).join(', ');
  const posted = room.createdAt ? new Date(room.createdAt) : null;
  const prefetch = () => {
    void queryClient.prefetchQuery(roomDetailOptions(room.id, user?.id));
    void import('../pages/RoomDetails');
  };

  return (
    <article className="listing-card">
      <button className="listing-save" aria-label={saved ? 'Bỏ lưu phòng' : 'Lưu phòng yêu thích'} aria-pressed={saved} onClick={event => onSave(room.id, event)}>
        <Heart size={16} fill={saved ? 'currentColor' : 'none'} />
      </button>
      <Link to={`/rooms/${room.id}`} className="listing-link" onMouseEnter={prefetch} onFocus={prefetch}>
        <TrustBadge score={room.landlordReputationScore} />
        <div className="listing-photo"><RoomImageSlider images={room.images} /></div>
        <div className="listing-copy">
          <strong>{room.price.toLocaleString('vi-VN')} đ/tháng</strong>
          <h3>{room.roomName}</h3>
          <div className="listing-meta">
            <span title={room.address}><MapPin size={14} />{locality}</span>
            <span><Maximize2 size={14} />{room.area} m²</span>
          </div>
          {(room.electricityPrice != null || room.waterPrice != null) && (
            <div className="listing-rates">
              {room.electricityPrice != null && <span>Điện {room.electricityPrice.toLocaleString('vi-VN')} đ/kWh</span>}
              {room.waterPrice != null && <span>Nước {room.waterPrice.toLocaleString('vi-VN')} đ/m³</span>}
            </div>
          )}
          <div className="listing-origin">
            {room.sampleListing ? <b>Phòng mẫu</b> : room.landlordVerified && <b><BadgeCheck size={14}/> Chủ đã xác thực</b>}
            {posted && Number.isFinite(posted.getTime()) && <time dateTime={room.createdAt}>Đăng {posted.toLocaleDateString('vi-VN')}</time>}
          </div>
        </div>
      </Link>
      {children}
    </article>
  );
}
