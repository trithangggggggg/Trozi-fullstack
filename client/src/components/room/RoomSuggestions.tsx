import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { useAuth } from '../../store/AuthContext';
import api from '../../apis/axiosClient';
import { RoomImageSlider } from '../RoomImageSlider';
import { SkeletonBox } from '../skeleton/SkeletonBox';
import '../TrustAndSuggestions.css';

interface Suggestion {
  id: number;
  roomName: string;
  address: string;
  area: number;
  price: number;
  images: { imageUrl: string; isCover: boolean }[];
  recommendationReasons: string[];
}
interface Result { content: Suggestion[]; source: string }

export function RoomSuggestions({ roomId }: { roomId?: number }) {
  const { user } = useAuth();
  const [searchId, setSearchId] = useState('');
  const personal = roomId == null;
  const saved = useQuery({
    queryKey: ['saved-searches', user?.id],
    enabled: personal && user?.role === 'TENANT',
    staleTime: 0,
    queryFn: ({ signal }) => api.get<{id: number; name: string}[]>('/tenant/saved-searches', { signal }).then(r => r.data),
  });
  const filters = Array.isArray(saved.data) ? saved.data : [];
  const selected = filters.some(f => String(f.id) === searchId) ? searchId : '';
  const results = useQuery({
    queryKey: ['rooms', 'suggestions', roomId ?? 'personal', personal ? user?.id : null, selected],
    enabled: !personal || user?.role === 'TENANT',
    staleTime: 0,
    refetchInterval: 60000,
    refetchOnWindowFocus: true,
    queryFn: ({ signal }) => api.get<Result>(personal ? '/tenant/recommendations' : '/public/rooms/' + roomId + '/similar',
      { signal, params: selected ? { searchId: selected } : undefined }).then(r => r.data),
  });
  const rooms = Array.isArray(results.data?.content) ? results.data.content : [];
  if (!personal && !rooms.length && !results.isError) return null;
  const title = personal ? 'Gợi ý phòng trọ cho bạn' : 'Phòng tương tự';
  return <section className="trozi-suggestions" aria-label={title}>
    <div className="suggestions-heading">
      <h3>{title}</h3>
      {personal && filters.length > 1 &&
        <select aria-label="Bộ lọc gợi ý" value={selected || filters[0].id} onChange={e => setSearchId(e.target.value)}>
          {filters.map(f => <option key={f.id} value={f.id}>{f.name}</option>)}
        </select>}
      <Link to="/rooms">Tìm phòng</Link>
    </div>
    {results.data?.source && <p>{results.data.source}</p>}
    {results.isPending ? <SkeletonBox height={150}/> : results.isError && !results.data ?
      <button className="btn btn-outline" onClick={() => results.refetch()}>Tải lại gợi ý</button> :
      !rooms.length ? <p>Chưa có phòng trống phù hợp. Hãy thử thay đổi bộ lọc tìm phòng.</p> :
      <div className="suggestion-cards">
        {rooms.map(room => <Link to={'/rooms/' + room.id} key={room.id}>
          <div className="suggestion-photo"><RoomImageSlider images={room.images}/></div>
          <div className="suggestion-detail">
            <strong>{room.price.toLocaleString('vi-VN')} đ/tháng</strong> · {room.area} m²
            <h4>{room.roomName}</h4>
            <span>{room.address}</span>
            <div>{room.recommendationReasons?.map(item => <small key={item}>{item}</small>)}</div>
          </div>
        </Link>)}
      </div>}
  </section>;
}
