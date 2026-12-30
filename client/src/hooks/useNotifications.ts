import { useCallback, useEffect, useRef, useState } from 'react';
import type Favico from 'favico.js';
import api from '../apis/axiosClient';
import { apiErrorMessage } from '../apis/apiError';
import type { Notification, Toast } from '../store/AuthContext';

import { troziCopy } from '../utils/brand';

function brandedNotification(item: Notification) {
  return { ...item, title: troziCopy(item.title ?? ''), content: troziCopy(item.content ?? '') };
}

function useUnreadBadge(count: number) {
  const icon = useRef<Favico | null>(null);
  useEffect(() => {
    if (icon.current) {
      icon.current.badge(count);
      return;
    }
    if (!count) return;
    let cancelled = false;
    void import('favico.js').then(({ default: Favico }) => {
      if (cancelled) return;
      icon.current = new Favico({ animation: 'popFade' });
      icon.current.badge(count);
    }).catch(() => { /* The in-app counter still works without the tab badge. */ });
    return () => { cancelled = true; };
  }, [count]);
}

export function useNotifications(userId: number | undefined, showToast: (message: string, type: Toast['type']) => void) {
  'use memo';
  const [notifications, setNotifications] = useState<Notification[]>([]);
  // A delayed poll must not undo a newer read, deletion or socket event.
  const revision = useRef(0);
  const invalidatePoll = useCallback(() => { revision.current++; }, []);
  const unreadCount = notifications.filter(n => !n.isRead).length;
  useUnreadBadge(unreadCount);

  useEffect(() => {
    if (!userId) return;
    const handleNotification = (event: Event) => {
      const incoming = (event as CustomEvent<Notification>).detail;
      if (!incoming?.id) return;
      invalidatePoll();
      setNotifications(prev => prev.some(n => n.id === incoming.id) ? prev : [brandedNotification(incoming), ...prev]);
      if (incoming.title) showToast(troziCopy(incoming.title), 'info');
    };
    window.addEventListener('trozi:notification', handleNotification);
    return () => window.removeEventListener('trozi:notification', handleNotification);
  }, [userId, showToast, invalidatePoll]);

  const fetchNotifications = useCallback(async () => {
    if (!userId) return;
    const request = ++revision.current;
    try {
      const { data } = await api.get<Notification[]>('/notifications');
      if (revision.current === request && Array.isArray(data)) setNotifications(data.map(brandedNotification));
    } catch (error) {
      if (revision.current === request) console.error('Lỗi khi tải thông báo', error);
    }
  }, [userId]);

  useEffect(() => {
    if (!userId) return;
    void fetchNotifications();
    const timer = window.setInterval(() => {
      if (!document.hidden) void fetchNotifications();
    }, 30_000);
    return () => {
      window.clearInterval(timer);
      invalidatePoll();
    };
  }, [userId, fetchNotifications, invalidatePoll]);

  const markAsRead = async (id: number) => {
    try {
      await api.put(`/notifications/${id}/read`);
      invalidatePoll();
      setNotifications(prev => prev.map(n => n.id === id ? { ...n, isRead: true } : n));
    } catch (error) {
      showToast(apiErrorMessage(error, 'Không thể đánh dấu đã đọc.'), 'error');
    }
  };

  const markAllAsRead = async () => {
    const ids = new Set(notifications.map(n => n.id));
    try {
      await api.put('/notifications/read-all');
      invalidatePoll();
      setNotifications(prev => prev.map(n => ids.has(n.id) ? { ...n, isRead: true } : n));
    } catch (error) {
      showToast(apiErrorMessage(error, 'Không thể đánh dấu tất cả đã đọc.'), 'error');
    }
  };

  const deleteNotification = async (id: number) => {
    try {
      await api.delete(`/notifications/${id}`);
      invalidatePoll();
      setNotifications(prev => prev.filter(n => n.id !== id));
      showToast('Đã xóa thông báo', 'success');
    } catch (error) {
      showToast(apiErrorMessage(error, 'Không thể xóa thông báo.'), 'error');
    }
  };

  const clearNotifications = () => {
    invalidatePoll();
    setNotifications([]);
  };

  return {
    notifications, unreadCount, fetchNotifications, markAsRead, markAllAsRead,
    deleteNotification, clearNotifications,
  };
}
