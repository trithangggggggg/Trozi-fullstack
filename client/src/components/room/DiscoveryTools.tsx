import { useState } from 'react';
import { Bell, BellOff, Bookmark, GraduationCap, Trash2 } from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import { isAxiosError } from 'axios';
import api from '../../apis/axiosClient';
import { useAuth } from '../../store/AuthContext';
import { matchCuratedPlaces, type GeoPlace } from '../../utils/vietnamGeocoder';
import { Sheet } from './TroziMatch';
import './Discovery.css';

const schools = matchCuratedPlaces('', 500).filter(p => /đại học|học viện|cao đẳng/i.test(p.name));
const url = '/tenant/saved-searches';
type Filters = Record<string, number | string | boolean | number[] | null>;
type Saved = { id: number; name: string; alerts: boolean; filters: Filters };

// Store only applied search fields, never arbitrary URL parameters or a user's session.
function criteria(params: URLSearchParams) {
  const values: Filters = {};
  for (const name of ['search','roomType','usage']) {
    const value = params.get(name);
    if (value) values[name] = value;
  }
  for (const name of ['priceMin','priceMax','areaMin','areaMax','minCapacity','floorMin','floorMax',
    'minRating','lat','lng','radius','budget','people']) {
    const value = params.get(name);
    if (value && Number.isFinite(Number(value))) values[name] = Number(value);
  }
  for (const name of ['availableOnly','verifiedOnly']) {
    if (params.get(name) === 'true') values[name] = true;
  }
  if (params.has('amenityIds')) values.amenityIds = params.getAll('amenityIds')
    .flatMap(ids => ids.split(',')).filter(Boolean).map(Number);
  return values;
}

function savedParams(filters: Filters) {
  const params = new URLSearchParams();
  for (const [key,value] of Object.entries(filters)) {
    if (value != null && value !== false && String(value)) params.set(key,String(value));
  }
  return params;
}

function SavedDialog({ filterKey, restore, close }: {
  filterKey: string; restore: (params: URLSearchParams) => void; close: () => void;
}) {
  const { user } = useAuth();
  const [name, setName] = useState('');
  const [alerts, setAlerts] = useState(false);
  const [busy,setBusy] = useState(false);
  const [feedback,setFeedback] = useState('');
  const [deleting,setDeleting] = useState<number>();
  const saved = useQuery({
    queryKey: ['saved-searches',user?.id], gcTime: 0, staleTime: 0,
    queryFn: async ({ signal }) => (await api.get<Saved[]>(url,{signal})).data,
  });
  const filters = criteria(new URLSearchParams(filterKey));
  async function change(action: 'save'|'toggle'|'delete', row?: Saved) {
    setBusy(true); setFeedback('');
    try {
      if (action === 'save') {
        await api.post(url,{ name: name.trim(), alerts, filters });
        setName(''); setAlerts(false); setFeedback('Đã lưu bộ lọc.');
      } else if (action === 'toggle' && row) await api.put(url + '/' + row.id, null, {params:{alerts:!row.alerts}});
      else if (row) await api.delete(url + '/' + row.id);
      setDeleting(undefined);
      await saved.refetch();
    } catch (e) {
      setFeedback(isAxiosError(e) && e.response?.data?.message || 'Chưa thể cập nhật. Vui lòng thử lại.');
    } finally { setBusy(false); }
  }
  return <Sheet title="Bộ lọc đã lưu" close={close}>
    <form className="discovery-form" onSubmit={e => { e.preventDefault(); void change('save'); }}>
      <p>Lưu các điều kiện đang áp dụng. Bật “Chỉ hiện phòng trong mức dự toán” nếu muốn lưu cả giới hạn chi phí.</p>
      {filters.radius != null && <p>Bộ lọc này sẽ lưu cả tọa độ tâm và bán kính {filters.radius} km trong tài khoản của bạn.</p>}
      <label>Tên bộ lọc<input required maxLength={60} className="input-control" placeholder="VD Gần trường, dưới 3 triệu"
        value={name} onChange={e => setName(e.target.value)}/></label>
      <label className="discovery-check"><input type="checkbox" checked={alerts} onChange={e => setAlerts(e.target.checked)}/>
        Báo trong Trozi khi có phòng mới phù hợp</label>
      <small>Chỉ báo tin đang trống, tối đa một lần mỗi giờ cho mỗi bộ lọc.</small>
      <button className="btn btn-primary" disabled={busy || !name.trim()}>Lưu bộ lọc hiện tại</button>
      {feedback && <p role="status">{feedback}</p>}
      {saved.isError ? <button type="button" onClick={() => saved.refetch()}>Thử tải lại</button> :
        saved.isPending ? <p>Đang tải…</p> : saved.data?.map(row =>
        <div key={row.id} className="discovery-saved">
          <strong>{row.name}</strong>
          <div>
            <button type="button" disabled={busy} onClick={() => restore(savedParams(row.filters))}>Áp dụng</button>
            <button type="button" disabled={busy} aria-pressed={row.alerts} onClick={() => change('toggle',row)}>
              {row.alerts ? <Bell size={15}/> : <BellOff size={15}/>}{row.alerts ? 'Tắt báo tin' : 'Bật báo tin'}
            </button>
            <button type="button" disabled={busy} aria-label={'Xóa ' + row.name} onClick={() => setDeleting(row.id)}><Trash2 size={15}/></button>
          </div>
          {deleting===row.id && <div>
            <button type="button" disabled={busy} onClick={() => change('delete',row)}>Xác nhận xóa</button>
            <button type="button" onClick={() => setDeleting(undefined)}>Hủy</button>
          </div>}
        </div>)}
    </form>
  </Sheet>;
}

export function DiscoveryTools({ filterKey, restore, selectSchool, availableOnly, toggle }: {
  filterKey: string; restore: (params: URLSearchParams) => void; selectSchool: (school: GeoPlace, radius: string) => void;
  availableOnly: boolean; toggle: () => void;
}) {
  const { user } = useAuth();
  const [open, setOpen] = useState<'saved'|'school'>();
  const [text, setText] = useState('');
  const [km, setKm] = useState('3');
  const matches = text.trim() ? matchCuratedPlaces(text,100).filter(p =>
    /đại học|học viện|cao đẳng/i.test(p.name)) : schools;
  return <div className="discovery-tools">
    <label className="discovery-check"><input type="checkbox" checked={availableOnly} onChange={toggle}/> Chỉ phòng trống</label>
    <button type="button" onClick={() => setOpen('school')}><GraduationCap size={16}/> Gần trường</button>
    {user?.role === 'TENANT' && <button type="button" onClick={() => setOpen('saved')}>
      <Bookmark size={15}/> Lưu bộ lọc</button>}
    {open==='saved' && <SavedDialog filterKey={filterKey} close={() => setOpen(undefined)}
      restore={params => {restore(params); setOpen(undefined);}}/>}
    {open==='school' && <Sheet title="Tìm phòng gần trường" close={() => setOpen(undefined)}>
      <div className="discovery-form">
        <label>Trường hoặc tên viết tắt<input className="input-control" value={text}
          placeholder="VD Bách khoa, HUST" onChange={e => setText(e.target.value)}/></label>
        <label>Bán kính đường thẳng<select className="input-control" value={km} onChange={e => setKm(e.target.value)}>
          {[1,2,3,5,10].map(n => <option value={n} key={n}>{n} km</option>)}
        </select></label>
        <small>Chọn trường để thay từ khóa và tâm tìm kiếm hiện tại. Có thể ghim vị trí khác trong bộ lọc bản đồ.</small>
        {!matches.length && <p>Chưa có trường trong danh mục. Hãy tìm theo địa chỉ hoặc ghim trên bản đồ.</p>}
        <div className="discovery-schools">{matches.map(p =>
          <button type="button" key={p.id} onClick={() => {selectSchool(p,km); setOpen(undefined);}}>
            {p.name}<small>{p.address}</small>
          </button>)}</div>
      </div>
    </Sheet>}
  </div>;
}
