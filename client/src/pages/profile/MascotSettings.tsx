import { useState } from 'react';
import { Check, PawPrint, Save } from 'lucide-react';
import { coats, useMascotPreferences, type Coat } from '../../apis/mascot';
import { FoxCoat } from '../../components/FoxCoat';
import { useAuth } from '../../store/AuthContext';
import './MascotSettings.css';

export function MascotSettings() {
  const { showToast } = useAuth();
  const { userId, query, save } = useMascotPreferences();
  const [draft, setDraft] = useState<Coat>();
  if (!userId) return null;
  if (query.isPending) return <p role="status">Đang tải cài đặt linh vật…</p>;
  if (query.isError) return <p role="alert">Chưa tải được cài đặt linh vật.{' '}
    <button className="btn btn-outline" onClick={() => query.refetch()}>Thử lại</button></p>;

  const current = query.data.color ?? 'mint';
  const choice = draft ?? current;
  const coat = coats[choice] ?? coats.mint;

  return (
    <section className="mascot-settings">
      <h3><PawPrint size={20} /> Linh vật</h3>
      <div className="mascot-preview">
        <FoxCoat color={coat.color} />
        <div className="mascot-sprite" aria-hidden="true" />
        <div><strong>Cáo Trozi</strong><p>Kéo cáo trên trang chủ để thay đổi vị trí. Trozi sẽ nhớ vị trí này cho tài khoản của bạn.</p></div>
      </div>
      <fieldset disabled={save.isPending}>
        <legend>Màu linh vật</legend>
        <div className="mascot-options">
          {(Object.keys(coats) as Coat[]).map(key => (
            <label key={key}>
              <input type="radio" name="mascot-color" value={key} checked={choice === key} onChange={() => setDraft(key)} />
              <span style={{ backgroundColor: coats[key].color }}>{choice === key && <Check size={16} strokeWidth={3} />}</span>
              {coats[key].name}
            </label>
          ))}
        </div>
      </fieldset>
      <button type="button" className="btn btn-primary" disabled={choice === current || save.isPending}
        onClick={() => save.mutate({ color: choice }, { onSuccess: () => {
          setDraft(undefined);
          showToast('Đã lưu màu linh vật.');
        } })}>
        <Save size={17} /> {save.isPending ? 'Đang lưu…' : 'Lưu màu linh vật'}
      </button>
    </section>
  );
}
