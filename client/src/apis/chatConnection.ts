import { Client } from '@stomp/stompjs';
import SockJS from 'sockjs-client';
import { API_URL } from './axiosClient';
import { currentToken } from './session';
import { queryClient } from './queryClient';
import type { ChatMessage } from '../store/ChatContext';
import type { Notification } from '../store/AuthContext';

export function connectChat(onMessage: (message: ChatMessage) => void, onReconnect: () => void) {
  let disposed = false;
  let connectedBefore = false;
  const client = new Client({
    webSocketFactory: () => new SockJS(`${API_URL.replace('/api', '')}/ws`),
    beforeConnect: () => {
      const token = currentToken();
      client.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {};
    },
    reconnectDelay: 5000,
    onConnect: () => {
      if (disposed) return;
      client.subscribe('/user/queue/messages', msg => {
        if (disposed) return;
        try {
          onMessage(JSON.parse(msg.body) as ChatMessage);
        } catch (error) {
          console.error('Không đọc được tin nhắn', error);
        }
      });
      client.subscribe('/user/queue/notifications', msg => {
        if (disposed) return;
        try {
          const detail: Notification = JSON.parse(msg.body);
          if (detail.link === '/tenant/requests' || detail.link === '/landlord/requests') {
            void queryClient.invalidateQueries({ queryKey: ['portal', 'requests'] });
            void queryClient.invalidateQueries({ queryKey: ['rooms', 'detail'] });
          }
          window.dispatchEvent(new CustomEvent('trozi:notification', { detail }));
        } catch (error) {
          console.error('Không đọc được thông báo', error);
        }
      });
      if (connectedBefore) onReconnect();
      connectedBefore = true;
    },
    onStompError: frame => console.error('Không thể kết nối trò chuyện', frame.headers.message),
  });
  const reconnect = async () => {
    await client.deactivate({ force: true });
    if (!disposed) client.activate();
  };
  window.addEventListener('trozi:session-renewed', reconnect);
  client.activate();
  return () => {
    disposed = true;
    window.removeEventListener('trozi:session-renewed', reconnect);
    void client.deactivate();
  };
}
