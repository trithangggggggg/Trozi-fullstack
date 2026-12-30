import { useInvoicePage } from '../../hooks/useInvoicePage';
import { TableSkeleton } from '../../components/skeleton/TableSkeleton';
import { EscrowInfo } from '../../components/invoices/EscrowInfo';
import React, { useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useAuth } from '../../store/AuthContext';
import { useChat } from '../../store/ChatContext';
import { Plus, Send, Edit, Trash2, Search, Eye, CheckCircle, X, User, MapPin, Calendar, Wallet, Clock, AlertCircle, Ban } from 'lucide-react';
import api from '../../apis/axiosClient';
import { InvoiceDetailModal } from '../../components/invoices/InvoiceDetailModal';
import Swal from 'sweetalert2';
import { MeterSheet } from '../../components/invoices/MeterSheet';
import { meterLabels, type Readings } from '../../components/invoices/billing';
import { Receivables } from '../../components/invoices/Receivables';
import './LandlordInvoices.css';
import '../../components/invoices/MonthlyBilling.css';

type ContractOption = {
  id: number; roomName: string; tenantName: string; startDate: string; endDate: string;
  internetPrice: number | null; cleaningFee: number | null; headcount: number;
};

const field = (value?: number | null) => String(value ?? '');
const amount = (value: string) => value.trim() === '' ? null : Number(value);
const defaults = (contract?: ContractOption) => ({
  contractId: field(contract?.id),
  internetFee: field(contract?.internetPrice),
  serviceFee: contract?.cleaningFee == null ? '' : String(contract.cleaningFee * contract.headcount),
  electricityIndex: '', waterIndex: '', depositFee: '', additionalFee: '',
});

export const LandlordInvoices: React.FC = () => {
  const { showToast } = useAuth();
  const { sendMessage, startConversationWith } = useChat();
  const [tab, setTab] = useState('list');
  const [openedSheet, setOpenedSheet] = useState(false);
  const [readings, setReadings] = useState<Record<keyof Readings, string> | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [contracts, setContracts] = useState<ContractOption[]>([]);
  const [contractSearch, setContractSearch] = useState('');
  const [opening, setOpening] = useState(false);
  const [editingVersion, setEditingVersion] = useState<number>();
  const [editingId, setEditingId] = useState<number | null>(null);
  
  const [searchParams, setSearchParams] = useSearchParams();
  const showDetailId = searchParams.get('showDetail');

  const { filters, changeFilter, currentPage, setCurrentPage, totalPages,
    displayedInvoices, loading, failed, refetch } = useInvoicePage('landlord');

  const [formData, setFormData] = useState({
    contractId: '',
    month: new Date().getMonth() + 1,
    year: new Date().getFullYear(),
    electricityIndex: '',
    waterIndex: '',
    internetFee: '',
    serviceFee: '',
    depositFee: '',
    additionalFee: ''
  });

  const sending = React.useRef(false);
  const [sendingId, setSendingId] = useState<number>();
  const [sentVersions, setSentVersions] = useState<Record<number, number>>({});
  const options = contracts.filter(c =>
    [c.id, c.roomName, c.tenantName].join(' ').toLowerCase().includes(contractSearch.trim().toLowerCase()));
  const selectedContract = contracts.find(c => String(c.id) === formData.contractId);

  const handleOpenForm = async (invoice?: any) => {
    setContractSearch('');
    const meters = invoice?.readings;
    setReadings(meters ? {
      electricityStart: field(meters.electricityStart), electricityEnd: field(meters.electricityEnd),
      waterStart: field(meters.waterStart), waterEnd: field(meters.waterEnd),
    } : null);
    if (invoice) {
      setEditingId(invoice.id);
      setEditingVersion(invoice.version);
      setContracts([{ ...invoice, id: invoice.contractId }]);
      setFormData({
        contractId: String(invoice.contractId), month: invoice.month, year: invoice.year,
        electricityIndex: field(invoice.electricityIndex), waterIndex: field(invoice.waterIndex),
        internetFee: field(invoice.internetFee), serviceFee: field(invoice.serviceFee),
        depositFee: field(invoice.depositFee), additionalFee: field(invoice.additionalFee),
      });
      setShowForm(true);
      return;
    }
    setOpening(true);
    try {
      const { data } = await api.get<ContractOption[]>('/v1/invoices/landlord/contracts');
      if (!data.length) {
        showToast('Chưa có hợp đồng đang hiệu lực để lập hóa đơn.', 'error');
        return;
      }
      setContracts(data);
      setEditingId(null);
      setEditingVersion(undefined);
      setFormData({
        ...defaults(data.length === 1 ? data[0] : undefined),
        month: new Date().getMonth() + 1, year: new Date().getFullYear(),
      });
      setShowForm(true);
    } catch {
      showToast('Lỗi khi tải danh sách hợp đồng', 'error');
    } finally {
      setOpening(false);
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submitting || !formData.contractId) return;
    setSubmitting(true);
    try {
      const payload = {
        ...formData,
        version: editingVersion,
        readings: readings && Object.fromEntries(Object.entries(readings).map(([key, value]) => [key, amount(value)])),
        electricityIndex: readings ? null : amount(formData.electricityIndex),
        waterIndex: readings ? null : amount(formData.waterIndex),
        internetFee: amount(formData.internetFee),
        serviceFee: amount(formData.serviceFee),
        depositFee: amount(formData.depositFee),
        additionalFee: amount(formData.additionalFee),
      };

      if (editingId) {
        await api.put(`/v1/invoices/landlord/${editingId}`, payload);
        showToast('Cập nhật hóa đơn thành công', 'success');
      } else {
        await api.post('/v1/invoices/landlord', payload);
        showToast('Chốt điện nước thành công', 'success');
      }
      setShowForm(false);
    } catch (err: any) {
      if (err.response?.status === 409) void refetch();
      showToast(err.response?.data?.message || 'Lỗi khi lưu hóa đơn', 'error');
    } finally {
      setSubmitting(false);
    }
  };

  const handleDelete = async (id: number, version?: number) => {
    const result = await Swal.fire({
      title: 'Xác nhận xóa?',
      text: 'Bạn có chắc chắn muốn xóa hóa đơn này? Thao tác này không thể hoàn tác!',
      icon: 'warning',
      showCancelButton: true,
      confirmButtonText: 'Xóa hóa đơn',
      cancelButtonText: 'Hủy',
      confirmButtonColor: '#ef4444',
    });

    if (!result.isConfirmed) return;

    try {
      await api.delete(`/v1/invoices/landlord/${id}`, { params: { version } });
      showToast('Đã xóa hóa đơn', 'success');
    } catch (err: any) {
      if (err.response?.status === 409) void refetch();
      showToast(err.response?.data?.message || 'Lỗi khi xóa hóa đơn', 'error');
    }
  };

  const handleSendViaChat = async (inv: any, alreadySent: boolean) => {
    if (sending.current) return;
    sending.current = true;
    setSendingId(inv.id);
    try {
      const conv = await startConversationWith(inv.tenantId, inv.roomId);
      if (!conv || conv.partnerId !== inv.tenantId || conv.roomId !== inv.roomId) {
        showToast('Không mở được cuộc trò chuyện của phòng này.', 'error');
        return;
      }
      if (alreadySent) return;
      const sent = await sendMessage(
        inv.tenantId,
        `Hóa đơn tháng ${inv.month}/${inv.year} · ${inv.roomName}`,
        inv.roomId,
        'INVOICE',
        inv.id,
        conv.id
      );
      if (sent) {
        setSentVersions(prev => ({ ...prev, [inv.id]: inv.version ?? 0 }));
        showToast('Đã gửi hóa đơn qua tin nhắn!', 'success');
      }
      await refetch();
    } catch {
      showToast('Lỗi khi gửi hóa đơn qua tin nhắn', 'error');
    } finally {
      sending.current = false;
      setSendingId(undefined);
    }
  };

  const invoiceChatButton = (inv: any) => {
    const alreadySent = inv.sentToChat || sentVersions[inv.id] === (inv.version ?? 0);
    return <button type="button" className="btn btn-outline btn-sm" disabled={sendingId !== undefined}
      onClick={() => handleSendViaChat(inv, alreadySent)}>
      <Send size={14}/>{sendingId === inv.id ? 'Đang mở…' : alreadySent ? 'Mở chat' : 'Gửi hóa đơn'}
    </button>;
  };

  const handleConfirmPaid = async (invoiceId: number) => {
    const result = await Swal.fire({
      title: 'Xác nhận thanh toán?',
      text: 'Hãy đối chiếu giao dịch ngân hàng trước khi xác nhận đã nhận đủ tiền cho hóa đơn #' + invoiceId + '.',
      icon: 'question',
      showCancelButton: true,
      confirmButtonText: 'Đã nhận tiền',
      cancelButtonText: 'Hủy',
      confirmButtonColor: '#10b981',
    });

    if (!result.isConfirmed) return;

    try {
      await api.put(`/v1/invoices/${invoiceId}/pay`);
      showToast('Xác nhận thanh toán thành công!', 'success');
    } catch (err: any) {
      if (err.response?.status === 409) void refetch();
      showToast(err.response?.data?.message || 'Lỗi khi xác nhận', 'error');
    }
  };

  const showDetail = (id: number) => setSearchParams({ showDetail: String(id) });

  return (
    <div className="animate-fadeIn">
      <div className="portal-title-row">
        <h2>Quản lý Hóa đơn</h2>
        {tab === 'list' && <button className="btn btn-primary" disabled={opening} onClick={() => handleOpenForm()}>
          <Plus size={16} /> Chốt điện nước tháng này
        </button>}
      </div>
      <nav className="billing-tabs" aria-label="Quản lý thu tiền">
        <button aria-pressed={tab === 'list'} onClick={() => setTab('list')}>Hóa đơn</button>
        <button aria-pressed={tab === 'meters'} onClick={() => { setOpenedSheet(true); setTab('meters'); }}>
          Điện nước &amp; chốt hàng loạt
        </button>
        <button aria-pressed={tab === 'debt'} onClick={() => setTab('debt')}>Công nợ</button>
      </nav>
      {openedSheet && <div hidden={tab !== 'meters'}><MeterSheet detail={showDetail}/></div>}
      {tab === 'debt' && <Receivables detail={showDetail} confirm={handleConfirmPaid}/>}
      {tab === 'list' && <>

      <div style={{ 
        marginBottom: '1.5rem', 
        padding: '1rem 1.5rem', 
        display: 'flex', 
        flexDirection: 'row',
        flexWrap: 'wrap',
        gap: '1rem', 
        alignItems: 'center',
        backgroundColor: 'var(--bg-card)',
        borderRadius: '12px',
        boxShadow: '0 2px 8px rgba(0,0,0,0.05)',
        border: '1px solid var(--border-color)'
      }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', color: 'var(--text-muted)' }}>
          <Search size={20} />
          <span style={{ fontWeight: 500 }}>Bộ lọc:</span>
        </div>
        <select 
          className="input-control" 
          style={{ width: '160px', padding: '8px 12px', margin: 0 }}
          value={filters.month}
          onChange={(e) => { changeFilter('month', e.target.value); }}
        >
          <option value="">Tất cả tháng</option>
          {[1,2,3,4,5,6,7,8,9,10,11,12].map(m => <option key={m} value={m}>Tháng {m}</option>)}
        </select>
        <input 
          type="number" 
          placeholder="Năm (VD: 2024)" 
          className="input-control" 
          style={{ width: '140px', padding: '8px 12px', margin: 0 }}
          value={filters.year}
          onChange={(e) => { changeFilter('year', e.target.value); }}
        />
        <select 
          className="input-control" 
          style={{ width: '180px', padding: '8px 12px', margin: 0 }}
          value={filters.status}
          onChange={(e) => { changeFilter('status', e.target.value); }}
        >
          <option value="">Tất cả trạng thái</option>
          <option value="UNPAID">Chưa thanh toán</option>
          <option value="PENDING_CONFIRM">Chờ xác nhận</option>
          <option value="CANCELLED">Đã hủy</option>
          <option value="OVERDUE">Quá hạn</option>
          <option value="PAID">Đã thanh toán</option>
        </select>
        <input 
          type="text" 
          placeholder="Tìm theo khách, phòng..." 
          className="input-control" 
          style={{ width: '220px', padding: '8px 12px', margin: 0 }}
          value={filters.search}
          onChange={(e) => changeFilter('search', e.target.value)}
        />
      </div>

      {showForm && (
        <div className="modal-overlay" onClick={() => !submitting && setShowForm(false)}>
          <div className="auth-card contract-modal-shell" style={{ width: 'min(95vw, 700px)', maxWidth: '700px' }} onClick={(e) => e.stopPropagation()}>
            <div className="modal-header contract-modal-header">
              <h3 style={{ color: 'var(--text-heading)', margin: 0 }}>{editingId ? 'Chỉnh sửa hóa đơn' : 'Chốt số điện nước'}</h3>
              <button type="button" className="close-btn" aria-label="Đóng" disabled={submitting} onClick={() => setShowForm(false)}>
                <X size={16} />
              </button>
            </div>
            
            <div className="contract-modal-body">
            <form onSubmit={handleSubmit} className="auth-form" style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '1.15rem' }}>
              <div className="form-group" style={{ gridColumn: '1 / -1' }}>
                <label htmlFor="invoice-contract">Chọn hợp đồng cần chốt</label>
                {!editingId && contracts.length > 1 && (
                  <input type="search" className="input-control" placeholder="Tìm mã hợp đồng, phòng hoặc khách thuê"
                    value={contractSearch} onChange={e => {
                      setContractSearch(e.target.value);
                      if (formData.contractId) setFormData({ ...formData, ...defaults() });
                    }} />
                )}
                <select id="invoice-contract" className="input-control" required disabled={!!editingId}
                  value={formData.contractId}
                  onChange={e => {
                    const contract = contracts.find(c => String(c.id) === e.target.value);
                    setFormData({ ...formData, ...defaults(contract) });
                  }}
                  style={{ backgroundColor: 'var(--bg-card)', border: '1px solid var(--border-color)' }}
                >
                  <option value="">-- Bấm để chọn hợp đồng đang hoạt động --</option>
                  {options.map(c => (
                    <option key={c.id} value={c.id}>#{c.id} · Phòng {c.roomName} - Khách thuê: {c.tenantName}</option>
                  ))}
                </select>
                {!options.length && <small>Không tìm thấy hợp đồng phù hợp.</small>}
                {!editingId && selectedContract && <small>Thời hạn từ {selectedContract.startDate} đến {selectedContract.endDate}</small>}
              </div>

              <div className="form-group">
                <label>Kỳ hóa đơn (Tháng)</label>
                <input type="number" className="input-control" min="1" max="12" disabled={!!readings} required
                  value={formData.month} onChange={e => setFormData({...formData, month: Number(e.target.value)})} />
              </div>
              <div className="form-group">
                <label>Kỳ hóa đơn (Năm)</label>
                <input type="number" className="input-control" min="2000" max="2100" disabled={!!readings} required
                  value={formData.year} onChange={e => setFormData({...formData, year: Number(e.target.value)})} />
              </div>

              {readings ? (Object.keys(meterLabels) as (keyof Readings)[]).map(key =>
                <label key={key}>{meterLabels[key]}
                  <input className="input-control" type="number" min="0" max="999999999" step="0.001" required
                    value={readings[key]} onChange={e => setReadings({ ...readings, [key]: e.target.value })}/>
                </label>) : <>
              <div className="form-group">
                <label>Chỉ số điện tiêu thụ (kWh)</label>
                <div style={{ position: 'relative' }}>
                  <input type="number" min="0" className="input-control"
                    value={formData.electricityIndex} onChange={e => setFormData({...formData, electricityIndex: e.target.value})} 
                    placeholder="Ví dụ: 150" />
                  <span style={{ position: 'absolute', right: '15px', top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)', fontSize: '0.85rem' }}>kWh</span>
                </div>
              </div>
              <div className="form-group">
                <label>Chỉ số nước tiêu thụ (Khối)</label>
                <div style={{ position: 'relative' }}>
                  <input type="number" min="0" className="input-control"
                    value={formData.waterIndex} onChange={e => setFormData({...formData, waterIndex: e.target.value})} 
                    placeholder="Ví dụ: 5" />
                  <span style={{ position: 'absolute', right: '15px', top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)', fontSize: '0.85rem' }}>Khối</span>
                </div>
              </div>

              </>}
              <small style={{ gridColumn: '1 / -1' }}>
                Để trống để tính dịch vụ theo số người và Internet theo phòng. Nhập 0 để miễn phí. Phí gửi xe nếu có cần ghi vào khoản bổ sung.
              </small>
              <div className="form-group">
                <label>Tiền Dịch Vụ / Rác (Tùy chọn)</label>
                <div style={{ position: 'relative' }}>
                  <input type="number" min="0" className="input-control"
                    value={formData.serviceFee} onChange={e => setFormData({...formData, serviceFee: e.target.value})} 
                    placeholder="Ví dụ: 50000" />
                  <span style={{ position: 'absolute', right: '15px', top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)', fontSize: '0.85rem' }}>VNĐ</span>
                </div>
              </div>
              <div className="form-group">
                <label>Tiền Internet (Tùy chọn)</label>
                <div style={{ position: 'relative' }}>
                  <input type="number" min="0" className="input-control"
                    value={formData.internetFee} onChange={e => setFormData({...formData, internetFee: e.target.value})} 
                    placeholder="Ví dụ: 100000" />
                  <span style={{ position: 'absolute', right: '15px', top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)', fontSize: '0.85rem' }}>VNĐ</span>
                </div>
              </div>
              <div className="form-group">
                <label>Tiền cọc bổ sung (nếu có)</label>
                <div style={{ position: 'relative' }}>
                  <input type="number" min="0" className="input-control"
                    value={formData.depositFee} onChange={e => setFormData({...formData, depositFee: e.target.value})} 
                    placeholder="Không nhập lại tiền cọc kỳ đầu" />
                  <span style={{ position: 'absolute', right: '15px', top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)', fontSize: '0.85rem' }}>VNĐ</span>
                </div>
              </div>
              <div className="form-group">
                <label>Tiền phát sinh (nếu có)</label>
                <div style={{ position: 'relative' }}>
                  <input type="number" min="0" className="input-control"
                    value={formData.additionalFee} onChange={e => setFormData({...formData, additionalFee: e.target.value})} 
                    placeholder="Các chi phí phát sinh khác..." />
                  <span style={{ position: 'absolute', right: '15px', top: '50%', transform: 'translateY(-50%)', color: 'var(--text-muted)', fontSize: '0.85rem' }}>VNĐ</span>
                </div>
              </div>
              
              <div style={{ gridColumn: '1 / -1', display: 'flex', gap: '1rem', marginTop: '1rem', paddingTop: '1.5rem', borderTop: '1px solid var(--border-color)' }}>
                <button type="button" className="btn btn-outline" style={{ flex: 1 }} disabled={submitting} onClick={() => setShowForm(false)}>
                  Hủy bỏ
                </button>
                <button type="submit" className="btn btn-primary" style={{ flex: 1 }} disabled={submitting}>
                  {submitting ? 'Đang xử lý...' : (editingId ? 'Lưu thay đổi' : 'Xác nhận tạo Hóa Đơn')}
                </button>
              </div>
            </form>
            </div>
          </div>
        </div>
      )}

      {loading ? (
        <TableSkeleton />
      ) : failed ? (
        <button className="btn btn-outline" onClick={() => refetch()}>Tải lại hóa đơn</button>
      ) : displayedInvoices.length === 0 ? (
        <div className="empty-state">
          <div className="empty-state-icon">💰</div>
          <h3>Không tìm thấy hóa đơn nào</h3>
          <p>Chưa có dữ liệu hoặc không khớp với bộ lọc/từ khóa tìm kiếm của bạn.</p>
        </div>
      ) : (
        <>
          <div className="table-container landlord-invoices-table-wrap desktop-only-table">
            <table className="portal-table landlord-invoices-table">
              <thead>
                <tr>
                  <th style={{ textAlign: 'center', width: '64px' }}>#</th>
                  <th>Khách thuê</th>
                  <th>Phòng trọ</th>
                  <th>Kỳ &amp; hạn nộp</th>
                  <th>Tổng tiền</th>
                  <th style={{ textAlign: 'center' }}>Trạng thái</th>
                  <th>Giải ngân</th>
                  <th style={{ textAlign: 'center', width: '132px' }}>Hành động</th>
                </tr>
              </thead>
              <tbody>
                {displayedInvoices.map(inv => {
                  const fmtDate = (d?: string) => {
                    if (!d) return '—';
                    const m = d.match(/^(\d{4})-(\d{2})-(\d{2})/);
                    return m ? `${m[3]}/${m[2]}/${m[1]}` : d;
                  };
                  const statusMeta = (() => {
                    switch (inv.status) {
                      case 'PAID': return { cls: 'inv-status-pill--paid', icon: <CheckCircle size={13} />, label: 'Đã thanh toán' };
                      case 'PENDING_CONFIRM': return { cls: 'inv-status-pill--pending', icon: <Clock size={13} />, label: 'Chờ xác nhận' };
                      case 'OVERDUE': return { cls: 'inv-status-pill--overdue', icon: <AlertCircle size={13} />, label: 'Quá hạn' };
                      case 'CANCELLED': return { cls: 'inv-status-pill--cancelled', icon: <Ban size={13} />, label: 'Đã hủy' };
                      default: return { cls: 'inv-status-pill--unpaid', icon: <Clock size={13} />, label: 'Chưa thanh toán' };
                    }
                  })();
                  const otherServices = (inv.internetFee || 0) + (inv.serviceFee || 0) + (inv.additionalFee || 0);
                  return (
                  <tr key={inv.id}>
                    <td style={{ textAlign: 'center' }}>
                      <span className="inv-id-pill">#{inv.id}</span>
                    </td>
                    <td>
                      <div className="inv-tenant-cell">
                        <span className="inv-tenant-avatar"><User size={17} /></span>
                        <div>
                          <div className="inv-tenant-name">{inv.tenantName}</div>
                          <div className={`inv-tenant-tag ${inv.isFirstInvoice ? '' : 'inv-tenant-tag--monthly'}`}>
                            {inv.isFirstInvoice ? 'Hóa đơn kỳ đầu (Qua Sàn)' : 'Hóa đơn hàng tháng'}
                          </div>
                        </div>
                      </div>
                    </td>
                    <td>
                      <div className="inv-room-cell">
                        <div className="inv-room-title">
                          Phòng {inv.roomNumber || '—'} - {inv.roomName}
                        </div>
                        {inv.roomAddress && (
                          <div className="inv-room-address" title={inv.roomAddress}>
                            <MapPin size={13} />
                            <span>{inv.roomAddress}</span>
                          </div>
                        )}
                      </div>
                    </td>
                    <td>
                      <div className="inv-period-cell">
                        <span className="inv-period-row">
                          <Calendar size={14} /> Tháng {inv.month}/{inv.year}
                        </span>
                        <span className="inv-period-due">
                          <Calendar size={13} /> Hạn nộp: {fmtDate(inv.dueDate)}
                        </span>
                      </div>
                    </td>
                    <td>
                      <div className="inv-amount-cell">
                        <div className="inv-amount-total">
                          {inv.totalAmount?.toLocaleString('vi-VN')} đ
                        </div>
                        <div className="inv-amount-breakdown">
                          <span>Phòng: {(inv.roomFee || 0).toLocaleString('vi-VN')} đ</span>
                          {inv.depositFee > 0 && <span>Cọc HĐ: {inv.depositFee.toLocaleString('vi-VN')} đ</span>}
                          {inv.electricityFee > 0 && <span>Điện: {inv.electricityFee.toLocaleString('vi-VN')} đ</span>}
                          {inv.waterFee > 0 && <span>Nước: {inv.waterFee.toLocaleString('vi-VN')} đ</span>}
                          {otherServices > 0 && <span>Dịch vụ: {otherServices.toLocaleString('vi-VN')} đ</span>}
                        </div>
                      </div>
                    </td>
                    <td style={{ textAlign: 'center' }}>
                      <span className={`inv-status-pill ${statusMeta.cls}`}>
                        {statusMeta.icon} {statusMeta.label}
                      </span>
                    </td>
                    <td>
                      {inv.paymentRecipient === 'PLATFORM' && inv.status !== 'CANCELLED' ? (
                        <div className="inv-disburse-card">
                          <div className="inv-disburse-head">
                            <Wallet size={15} />
                            <EscrowInfo invoice={inv} />
                          </div>
                          <div className="inv-disburse-line">
                            <span>Phí Sàn {!inv.refundAmount && !inv.cancelledBeforeStart ? `(${Math.round(inv.platformCommissionRate * 100)}%)` : ''}:</span>
                            <strong>{(inv.platformCommissionAmount || 0).toLocaleString('vi-VN')} đ</strong>
                          </div>
                          {inv.tenantCashbackAmount > 0 && !inv.cancelledBeforeStart && inv.payoutStatus !== 'REFUNDED' && (
                            <div className="inv-disburse-line">
                              <span>Quà Sàn chi trả:</span>
                              <strong>{inv.tenantCashbackAmount.toLocaleString('vi-VN')} đ</strong>
                            </div>
                          )}
                          <div className="inv-disburse-line inv-disburse-line--net">
                            <span>Thực nhận:</span>
                            <strong>{(inv.landlordPayoutAmount || 0).toLocaleString('vi-VN')} đ</strong>
                          </div>
                        </div>
                      ) : (
                        <span className="inv-disburse-direct">
                          <Wallet size={13} /> Trực tiếp chủ trọ
                        </span>
                      )}
                    </td>
                    <td>
                      <div className="inv-actions-stack">
                        <button
                          onClick={() => setSearchParams({ showDetail: inv.id.toString() })}
                          className="btn btn-outline btn-sm"
                        >
                          <Eye size={14} /> Chi tiết
                        </button>
                        {invoiceChatButton(inv)}
                        {!inv.returnedOn && inv.paymentRecipient !== 'PLATFORM' && (inv.status === 'UNPAID' || inv.status === 'OVERDUE') && (
                          <div style={{ display: 'flex', gap: '5px' }}>
                            <button
                              onClick={() => handleOpenForm(inv)}
                              className="btn btn-outline btn-sm"
                              style={{ flex: 1, paddingInline: '6px' }}
                              title="Chỉnh sửa hóa đơn"
                            >
                              <Edit size={13} /> Sửa
                            </button>
                            <button
                              onClick={() => handleDelete(inv.id, inv.version)}
                              className="btn btn-outline btn-sm"
                              style={{ flex: 1, paddingInline: '6px', color: '#dc3545', borderColor: '#dc3545' }}
                              title="Xóa hóa đơn"
                            >
                              <Trash2 size={13} /> Xóa
                            </button>
                          </div>
                        )}
                        {inv.paymentRecipient !== 'PLATFORM' && inv.status === 'PENDING_CONFIRM' && (
                          <button
                            onClick={() => handleConfirmPaid(inv.id)}
                            className="btn btn-primary btn-sm"
                          >
                            <CheckCircle size={14} /> Xác nhận tiền
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          {/* Mobile Stitch Invoice Cards (<= 768px only) */}
          <div className="mobile-only-cards" aria-label="Danh sách hóa đơn di động">
            {displayedInvoices.map(inv => {
              const fmtDate = (d?: string) => {
                if (!d) return '—';
                const m = d.match(/^(\d{4})-(\d{2})-(\d{2})/);
                return m ? `${m[3]}/${m[2]}/${m[1]}` : d;
              };
              const statusMeta = (() => {
                switch (inv.status) {
                  case 'PAID': return { cls: 'inv-status-pill--paid', icon: <CheckCircle size={12} />, label: 'Đã thanh toán' };
                  case 'PENDING_CONFIRM': return { cls: 'inv-status-pill--pending', icon: <Clock size={12} />, label: 'Chờ xác nhận' };
                  case 'OVERDUE': return { cls: 'inv-status-pill--overdue', icon: <AlertCircle size={12} />, label: 'Quá hạn' };
                  case 'CANCELLED': return { cls: 'inv-status-pill--cancelled', icon: <Ban size={12} />, label: 'Đã hủy' };
                  default: return { cls: 'inv-status-pill--unpaid', icon: <Clock size={12} />, label: 'Chưa thanh toán' };
                }
              })();
              return (
                <article key={inv.id} className="m-card">
                  <div className="m-card-head-between">
                    <div style={{ display: 'flex', alignItems: 'center', gap: '10px', minWidth: 0 }}>
                      <span className="m-id-circle">#{inv.id}</span>
                      <div style={{ minWidth: 0 }}>
                        <div className="m-card-title">{inv.tenantName}</div>
                        <div style={{ fontSize: '12px', fontWeight: 600, color: inv.isFirstInvoice ? 'var(--primary)' : 'var(--text-muted)' }}>
                          {inv.isFirstInvoice ? 'Hóa đơn kỳ đầu (Qua Sàn)' : 'Hóa đơn hàng tháng'}
                        </div>
                      </div>
                    </div>
                    <span className={`inv-status-pill ${statusMeta.cls}`} style={{ fontSize: '11.5px', padding: '4px 9px' }}>
                      {statusMeta.icon} {statusMeta.label}
                    </span>
                  </div>

                  <div className="m-card-divider">
                    <div style={{ fontWeight: 700, fontSize: '13.5px', color: 'var(--text-heading)' }}>
                      Phòng {inv.roomNumber || '—'} - {inv.roomName}
                    </div>
                    {inv.roomAddress && (
                      <div className="m-card-sub">{inv.roomAddress}</div>
                    )}

                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: '8px', marginTop: '4px' }}>
                      <div>
                        <div style={{ fontWeight: 700, fontSize: '13px', color: 'var(--text-heading)' }}>Tháng {inv.month}/{inv.year}</div>
                        <div className="m-card-sub">Hạn nộp: {fmtDate(inv.dueDate)}</div>
                      </div>
                      <div style={{ textAlign: 'right' }}>
                        <div className="m-card-price" style={{ fontSize: '16px' }}>{inv.totalAmount?.toLocaleString('vi-VN')} đ</div>
                        <div className="m-card-sub">
                          Phòng: {(inv.roomFee || 0).toLocaleString('vi-VN')} đ{inv.depositFee > 0 ? ` · Cọc: ${inv.depositFee.toLocaleString('vi-VN')} đ` : ''}
                        </div>
                      </div>
                    </div>

                    {inv.paymentRecipient === 'PLATFORM' && inv.status !== 'CANCELLED' ? (
                      <div className="m-mint-box" style={{ marginTop: '4px' }}>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '6px', fontWeight: 700, fontSize: '13px', color: 'var(--text-heading)' }}>
                          <Wallet size={15} style={{ color: 'var(--primary)' }} />
                          <EscrowInfo invoice={inv} />
                        </div>
                        <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '12.5px', color: 'var(--text-muted)' }}>
                          <span>Phí Sàn {!inv.refundAmount && !inv.cancelledBeforeStart ? `(${Math.round(inv.platformCommissionRate * 100)}%)` : ''}:</span>
                          <strong style={{ color: 'var(--text-heading)' }}>{(inv.platformCommissionAmount || 0).toLocaleString('vi-VN')} đ</strong>
                        </div>
                        <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '13px', color: 'var(--text-muted)' }}>
                          <span>Thực nhận:</span>
                          <strong style={{ color: 'var(--primary)', fontWeight: 800 }}>{(inv.landlordPayoutAmount || 0).toLocaleString('vi-VN')} đ</strong>
                        </div>
                      </div>
                    ) : (
                      <div className="m-card-sub" style={{ marginTop: '2px' }}>💳 Thu trực tiếp chủ trọ</div>
                    )}
                  </div>

                  <div className="m-card-actions">
                    <button type="button" onClick={() => setSearchParams({ showDetail: inv.id.toString() })} className="btn btn-outline btn-sm">
                      <Eye size={14} /> Chi tiết
                    </button>
                    {invoiceChatButton(inv)}
                    {!inv.returnedOn && inv.paymentRecipient !== 'PLATFORM' && (inv.status === 'UNPAID' || inv.status === 'OVERDUE') && (
                      <button type="button" onClick={() => handleOpenForm(inv)} className="btn btn-outline btn-sm">
                        <Edit size={13} /> Sửa
                      </button>
                    )}
                    {inv.paymentRecipient !== 'PLATFORM' && inv.status === 'PENDING_CONFIRM' && (
                      <button type="button" onClick={() => handleConfirmPaid(inv.id)} className="btn btn-primary btn-sm">
                        <CheckCircle size={14} /> Xác nhận tiền
                      </button>
                    )}
                  </div>
                </article>
              );
            })}
          </div>
          
          <div style={{ display: 'flex', justifyContent: 'center', alignItems: 'center', gap: '1rem', marginTop: '1rem' }}>
            <button className="btn btn-outline" disabled={currentPage === 1} onClick={() => setCurrentPage(currentPage - 1)}>
              Trang trước
            </button>
            <span style={{ fontWeight: '500' }}>Trang {currentPage} / {totalPages === 0 ? 1 : totalPages}</span>
            <button className="btn btn-outline" disabled={currentPage === totalPages} onClick={() => setCurrentPage(currentPage + 1)}>
              Trang tiếp
            </button>
          </div>
        </>
      )}

      </>}
      <InvoiceDetailModal 
        open={!!showDetailId} 
        invoiceId={showDetailId ? Number(showDetailId) : null} 
        onClose={() => { searchParams.delete('showDetail'); setSearchParams(searchParams); }} 
      />
    </div>
  );
};
