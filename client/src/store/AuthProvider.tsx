import { verifiedRequest, VerificationCancelled } from '../components/actionOtp';
import { queryClient } from '../apis/queryClient';
import React, { useState, useEffect, useCallback } from 'react';
import { createPortal } from 'react-dom';
import api from '../apis/axiosClient';
import { currentToken, sessionGeneration, setSession, watchSession } from '../apis/session';
import { apiErrorMessage } from '../apis/apiError';
import type { User } from '../types';
import { X } from 'lucide-react';
import { AuthContext, type Registration, type Toast } from './AuthContext';
import { useNotifications } from '../hooks/useNotifications';

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  'use memo';
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState(true);
  const [toast, setToast] = useState<Toast | null>(null);
  const [isLogoutModalOpen, setIsLogoutModalOpen] = useState(false);
  const [sessionUnavailable, setSessionUnavailable] = useState(false);
  const [retry, setRetry] = useState(0);

  const showToast = useCallback((message: string, type: 'success' | 'error' | 'warning' | 'info' = 'success') => {
    setToast({ message, type });
  }, []);
  const { clearNotifications, ...notices } = useNotifications(user?.id, showToast);

  useEffect(() => {
    if (!toast) return;
    const timer = window.setTimeout(() => setToast(null), 3000);
    return () => window.clearTimeout(timer);
  }, [toast]);

  useEffect(() => watchSession(() => {
    queryClient.clear();
    setUser(null);
    setLoading(true);
    window.location.reload();
  }), []);

  useEffect(() => {
    if (!currentToken() || window.location.pathname === '/oauth2/redirect') {
      setLoading(false);
      return;
    }
    const generation = sessionGeneration();
    // Do not render cached account details until the server verifies the current session.
    const controller = new AbortController();
    const { signal } = controller;
    api.get('/users/profile', { signal, timeout: 15000 })
      .then(({ data }) => {
        if (signal.aborted || generation !== sessionGeneration() || !currentToken()) return;
        if (!data?.id || !data.role) throw new Error('Invalid profile');
        setUser(data);
        setLoading(false);
      })
      .catch(() => {
        if (!signal.aborted && generation === sessionGeneration() && currentToken()) setSessionUnavailable(true);
      });
    return () => controller.abort();
  }, [retry]);

  const login = async (email: string, password: string, allowedRoles?: string[]) => {
    const { data } = await verifiedRequest('post', '/auth/login', { email: email.trim(), password }, 'Xác minh đăng nhập')
      .catch(error => {
        if (error instanceof VerificationCancelled) throw error;
        const message = apiErrorMessage(error, 'Đăng nhập thất bại');
        showToast(message, 'error');
        throw new Error(message);
      });
    const { token, refreshToken: _refreshToken, ...userData } = data;
    if (allowedRoles && !allowedRoles.includes(userData.role)) {
      const message = 'Tài khoản của bạn không có quyền truy cập cổng này.';
      showToast(message, 'error');
      await api.post('/auth/logout', {});
      throw new Error(message);
    }

    queryClient.clear();
    setSession(token);
    setUser(userData);
    showToast('Đăng nhập thành công', 'success');
  };

  const submitRegistration = async (url: string, data: object, success: string, failure: string) => {
    try {
      const res = await api.post<{ message?: string }>(url, data);
      showToast(res.data?.message || success, 'success');
    } catch (err) {
      const message = apiErrorMessage(err, failure);
      showToast(message, 'error');
      throw new Error(message);
    }
  };

  const registerUser = (data: Registration) => submitRegistration('/auth/register', data,
    'Đăng ký thành công! Vui lòng kiểm tra email để lấy mã OTP.', 'Đăng ký thất bại');

  const verifyRegisterOtp = (email: string, otpCode: string) => submitRegistration(
    '/auth/register/verify-otp', { email, otpCode }, 'Xác thực OTP thành công!', 'Xác thực OTP thất bại');

  const performLogout = () => {
    queryClient.clear();
    api.post('/auth/logout', {}).catch(() => {});
    setSession(null);
    setUser(null);
    clearNotifications();
  };

  const confirmLogout = () => {
    performLogout();
    setIsLogoutModalOpen(false);
    showToast('Đã đăng xuất', 'success');
  };

  const logout = () => {
    setIsLogoutModalOpen(true);
  };

  const saveAccount = async (url: string, data: object | undefined, success: string, failure: string) => {
    try {
      const { data: updated } = await api.put<User>(url, data);
      setUser(updated);
      if (updated.role !== user?.role) queryClient.clear();
      showToast(success, 'success');
    } catch (err) {
      showToast(apiErrorMessage(err, failure), 'error');
      throw err;
    }
  };

  const updateProfile = (
    fullName: string, phoneNumber: string, avatar: string | null, dob?: string, hktt?: string,
    idCardNumber?: string, idCardDate?: string, idCardPlace?: string, bankName?: string,
    bankAccountNumber?: string, bankAccountName?: string
  ) => saveAccount('/users/profile', {
    fullName, phoneNumber, avatar, dob, hktt, idCardNumber, idCardDate, idCardPlace,
    bankName, bankAccountNumber, bankAccountName
  }, 'Cập nhật thông tin thành công', 'Cập nhật thất bại');

  const upgradeRole = () => saveAccount('/users/upgrade-role', undefined,
    'Nâng cấp tài khoản thành công! Bây giờ bạn có thể đăng phòng.', 'Nâng cấp thất bại');

  const downgradeRole = () => saveAccount('/users/downgrade-role', undefined,
    'Đã hủy cấp quyền Chủ trọ và quay về Người thuê.', 'Hủy thất bại');

  return (
    <AuthContext.Provider value={{
      user, loading, login, logout, performLogout, registerUser, verifyRegisterOtp, updateProfile, upgradeRole, downgradeRole, showToast, toast, setUser,
      ...notices
    }}>
      {sessionUnavailable ? (
        <main role="alert" style={{ textAlign: 'center', padding: '3rem 1rem' }}>
          <h2>Chưa thể tải thông tin tài khoản</h2>
          <p>Kiểm tra kết nối rồi thử lại. Phiên đăng nhập của bạn vẫn được giữ trên thiết bị này.</p>
          <button className="btn btn-primary" onClick={() => {
            setSessionUnavailable(false);
            setRetry(value => value + 1);
          }}>Thử lại</button>
          <button className="btn btn-outline" onClick={() => {
            performLogout();
            setSessionUnavailable(false);
            setLoading(false);
          }}>Đăng xuất</button>
        </main>
      ) : children}
      {toast && createPortal(
        <div className="toast-container" role={toast.type === 'error' ? 'alert' : 'status'}>
          <div className={`toast ${toast.type}`}>
            <span>{toast.message}</span>
          </div>
        </div>,
        document.body
      )}
      {isLogoutModalOpen && (
        <div className="modal-overlay" style={{ zIndex: 11000 }} onClick={() => setIsLogoutModalOpen(false)}>
          <div className="modal-content" style={{ maxWidth: '400px' }} onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h3 style={{ fontWeight: 700 }}>Xác nhận đăng xuất</h3>
              <button type="button" onClick={() => setIsLogoutModalOpen(false)} className="close-btn" aria-label="Đóng"><X size={16} /></button>
            </div>
            <div className="modal-body" style={{ padding: '1.5rem', textAlign: 'center' }}>
              <p style={{ margin: 0, color: 'var(--text-main)', fontSize: '0.95rem' }}>
                Bạn có chắc chắn muốn đăng xuất khỏi tài khoản không?
              </p>
            </div>
            <div className="modal-footer" style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem' }}>
              <button
                onClick={() => setIsLogoutModalOpen(false)}
                className="btn btn-outline"
                style={{ padding: '0.5rem 1rem', borderRadius: '8px' }}
              >
                Hủy
              </button>
              <button
                onClick={confirmLogout}
                className="btn btn-danger"
                style={{ padding: '0.5rem 1rem', borderRadius: '8px' }}
              >
                Đăng xuất
              </button>
            </div>
          </div>
        </div>
      )}
    </AuthContext.Provider>
  );
};
