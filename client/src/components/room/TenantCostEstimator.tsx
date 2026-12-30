import React, { useState } from 'react';
import { Calculator, ShieldCheck, Users, Wallet } from 'lucide-react';
import './TenantCostEstimator.css';

import { useAuth } from '../../store/AuthContext';
import { defaults, estimate, fmt, readMatch, USAGE_PRESETS, type Costs, type UsageLevel } from '../../utils/troziMatch';

export const TenantCostEstimator: React.FC<Costs> = (room) => {
  const { price, depositAmount, electricityPrice, waterPrice, maxCapacity } = room;
  const { user } = useAuth();
  const [initial] = useState(() => readMatch('trozi-match:' + (user?.id ?? 'guest')) ?? defaults);
  const maxPeople = Math.max(1, Math.min(4, maxCapacity || 4));
  const [budget, setBudget] = useState(String(initial.budget || ''));
  const [people, setPeople] = useState(initial.people);
  const [usage, setUsage] = useState<UsageLevel>(initial.usage);
  const effectivePeople = Math.min(people, maxPeople);
  const { deposit, moveInTotal, estimatedKwh, estimatedWaterM3, elecCost, waterCost,
    fixedExtras, missing, monthlyTotal, perPerson } = estimate(room, effectivePeople, usage);
  const difference = Number(budget) - perPerson;

  return (
    <section className="tenant-estimator" aria-label="Dự toán chi phí cho người thuê">
      <div className="tenant-estimator-header">
        <h3 className="tenant-estimator-title">
          <Calculator size={18} style={{ color: 'var(--primary)' }} />
          Dự toán chi phí cho Người thuê
        </h3>
        <span className="tenant-estimator-badge">
          <ShieldCheck size={14} /> 0% phí môi giới
        </span>
      </div>

      <div className="tenant-estimator-grid">
        {/* Khối 1: Chi phí dọn vào ở kỳ đầu */}
        <div className="tenant-estimator-card">
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.65rem' }}>
            <h4>
              <Wallet size={15} style={{ color: 'var(--primary)' }} />
              Cần chuẩn bị khi dọn vào ở (Kỳ 1)
            </h4>
            <div className="tenant-estimator-rows">
              <div className="tenant-estimator-row">
                <span>Tiền phòng tháng đầu</span>
                <strong>{fmt(price)}</strong>
              </div>
              <div className="tenant-estimator-row">
                <span>
                  Tiền đặt cọc {depositAmount == null ? '(ước tính 1 tháng)' : '(theo hợp đồng)'}
                </span>
                <strong>{fmt(deposit)}</strong>
              </div>
              <div className="tenant-estimator-row">
                <span>Phí môi giới / Sàn</span>
                <strong style={{ color: 'var(--primary)' }}>0 đ (Miễn phí)</strong>
              </div>
            </div>
          </div>

          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.45rem' }}>
            <div className="tenant-estimator-total">
              <strong>Tiền thuê và cọc</strong>
              <strong>{fmt(moveInTotal)}</strong>
            </div>
            <p className="tenant-estimator-note">
              Xem phòng <strong>miễn phí</strong>. Nếu bạn đặt cọc giữ phòng, kiểm tra phần khấu trừ trên hóa đơn kỳ đầu.
            </p>
          </div>
        </div>

        {/* Khối 2: Ước tính chi phí hàng tháng & chia tiền ở ghép */}
        <div className="tenant-estimator-card">
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.65rem' }}>
            <h4>
              <Users size={15} style={{ color: 'var(--primary)' }} />
              Ước tính mỗi tháng
            </h4>

            <div className="tenant-estimator-controls">
              <div className="tenant-estimator-control-group">
                <span className="tenant-estimator-control-label">Số người ở</span>
                <div className="tenant-estimator-pills">
                  {Array.from({ length: maxPeople }, (_, idx) => idx + 1).map((n) => (
                    <button
                      key={n}
                      type="button"
                      className={`tenant-estimator-pill ${effectivePeople === n ? 'active' : ''}`}
                      onClick={() => setPeople(n)}
                    >
                      {n} người
                    </button>
                  ))}
                </div>
              </div>

              <div className="tenant-estimator-control-group">
                <span className="tenant-estimator-control-label">Mức dùng điện</span>
                <div className="tenant-estimator-pills">
                  {(Object.keys(USAGE_PRESETS) as UsageLevel[]).map((level) => (
                    <button
                      key={level}
                      type="button"
                      className={`tenant-estimator-pill ${usage === level ? 'active' : ''}`}
                      onClick={() => setUsage(level)}
                    >
                      {USAGE_PRESETS[level].label}
                    </button>
                  ))}
                </div>
              </div>
            </div>

            <div className="tenant-estimator-rows">
              <div className="tenant-estimator-row">
                <span>Tiền phòng cố định</span>
                <strong>{fmt(price)}</strong>
              </div>
              <div className="tenant-estimator-row">
                <span>
                  Điện (~{estimatedKwh} kWh{electricityPrice == null ? ', tạm tính' : ''})
                </span>
                <strong>{fmt(elecCost)}</strong>
              </div>
              <div className="tenant-estimator-row">
                <span>
                  Nước (~{estimatedWaterM3} m³{waterPrice == null ? ', tạm tính' : ''})
                </span>
                <strong>{fmt(waterCost)}</strong>
              </div>
              {fixedExtras > 0 && (
                <div className="tenant-estimator-row">
                  <span>Internet, vệ sinh ({effectivePeople} người) & gửi xe</span>
                  <strong>{fmt(fixedExtras)}</strong>
                </div>
              )}
            </div>
          </div>

          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.45rem' }}>
            <div className="tenant-estimator-total">
              <strong>Tổng dự kiến / tháng</strong>
              <strong>{fmt(monthlyTotal)}</strong>
            </div>
            {missing && <p className="tenant-estimator-note">Chưa tính {missing} vì chưa có đơn giá.</p>}
            {effectivePeople > 1 && (
              <div className="tenant-estimator-split">
                <span>Chia bình quân ({effectivePeople} người)</span>
                <strong>{fmt(perPerson)} / người</strong>
              </div>
            )}
            <label className="budget-check">
              Ngân sách mỗi người / tháng (đ)
              <input type="text" inputMode="numeric" placeholder="VD 3.000.000"
                value={budget ? Number(budget).toLocaleString('vi-VN') : ''}
                onChange={e => setBudget(e.target.value.replace(/\D/g, '').slice(0, 10))} />
            </label>
            <output className="budget-result" data-over={difference < 0}>
              {Number(budget) > 0 && (difference === 0 ? 'Vừa đủ theo dự toán' :
                (difference > 0 ? 'Dự kiến còn dư ' : 'Dự kiến vượt ') + fmt(Math.abs(difference)) + ' / người / tháng')}
            </output>
          </div>
        </div>
      </div>
    </section>
  );
};
