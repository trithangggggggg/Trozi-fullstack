import React, { useState, useEffect, useCallback } from 'react';
import { useAuth } from './AuthContext';
import { ChatContext, type ChatMessage, type Conversation } from './ChatContext';
import api from '../apis/axiosClient';
import { apiErrorMessage } from '../apis/apiError';

export const ChatProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  'use memo';
  const { user, showToast, fetchNotifications } = useAuth();
  const [conversations, setConversations] = useState<Conversation[]>([]);
  const [activeConversation, setActiveConversation] = useState<Conversation | null>(null);
  const [messages, setMessages] = useState<ChatMessage[]>([]);
  const [isChatOpen, setIsChatOpen] = useState(false);

  // Keep a ref to activeConversation to avoid stale closures in WebSocket event listeners
  const activeConversationRef = React.useRef<Conversation | null>(null);
  useEffect(() => {
    activeConversationRef.current = activeConversation;
  }, [activeConversation]);

  const conversationRequest = React.useRef(0);
  const messageRequest = React.useRef(0);
  const invalidatePendingChatRequests = useCallback(() => {
    conversationRequest.current++;
    messageRequest.current++;
  }, []);

  const fetchConversations = useCallback(async () => {
    const request = ++conversationRequest.current;
    if (!user) return;
    try {
      const res = await api.get('/chat/conversations?t=' + new Date().getTime());
      if (request !== conversationRequest.current) return;
      setConversations(Array.isArray(res.data) ? res.data : []);
    } catch (err) {
      console.error(err);
    }
  }, [user]);

  const fetchMessages = useCallback(async (conversationId: number) => {
    const request = ++messageRequest.current;
    try {
      const res = await api.get(`/chat/conversations/${conversationId}/messages?t=` + new Date().getTime());
      if (request !== messageRequest.current) return;
      setMessages(Array.isArray(res.data) ? res.data : []);
      // Mark as read
      await api.put(`/chat/conversations/${conversationId}/read`);
      if (request !== messageRequest.current) return;
      setConversations(prev => prev.map(c => c.id === conversationId ? { ...c, unreadCount: 0 } : c));
    } catch (err) {
      if (request === messageRequest.current) showToast(apiErrorMessage(err, 'Không thể tải tin nhắn.'), 'error');
    }
  }, [showToast]);

  useEffect(() => {
    if (!user) {
      setConversations([]);
      setActiveConversation(null);
      setMessages([]);
      setIsChatOpen(false);
      return;
    }

    let disposed = false;
    let disconnect: (() => void) | undefined;
    void fetchConversations();
    void import('../apis/chatConnection').then(({ connectChat }) => {
      // Signing out while the module is downloading must not open a late socket.
      if (disposed) return;
      disconnect = connectChat(message => {
        setMessages(prev => {
          const active = activeConversationRef.current;
          if (!active || Number(message.conversationId) !== Number(active.id)) return prev;
          return prev.some(m => m.id === message.id) ? prev : [...prev, message];
        });
        void fetchConversations();
      }, () => {
        void fetchNotifications();
        void fetchConversations();
        const active = activeConversationRef.current;
        if (active) void fetchMessages(active.id);
      });
    }).catch(() => {
      if (!disposed) showToast('Không thể tải trò chuyện trực tuyến. Vui lòng tải lại trang.', 'warning');
    });

    return () => {
      disposed = true;
      invalidatePendingChatRequests();
      disconnect?.();
    };
  }, [user, fetchMessages, fetchConversations, fetchNotifications, invalidatePendingChatRequests, showToast]);

  const openChat = (conversationId?: number) => {
    setIsChatOpen(true);
    if (conversationId) {
      const conv = conversations.find(c => c.id === conversationId);
      if (conv) {
        setActiveConversation(conv);
        fetchMessages(conversationId);
      }
    }
  };

  const closeChat = () => {
    setIsChatOpen(false);
  };

  const sendMessage = async (receiverId: number, content: string, roomId?: number, type: 'TEXT'|'INVOICE' = 'TEXT', attachmentId?: number, conversationId?: number) => {
    if (!conversationId) {
      showToast('Không xác định được đoạn chat. Vui lòng thử lại.', 'error');
      return false;
    }
    const payload = { receiverId, roomId, content, type, attachmentId, conversationId };

    let optimisticId: number | null = null;

    // Optimistic Update: Add message instantly to UI
    if (type === 'TEXT' && activeConversation?.id === conversationId && user) {
      optimisticId = Date.now(); // temporary ID
      const optimisticMsg: ChatMessage = {
        id: optimisticId,
        conversationId: activeConversation.id,
        senderId: user.id,
        senderName: user.fullName,
        senderAvatar: user.avatar,
        content,
        type,
        attachmentId: attachmentId ?? null,
        isRead: false,
        createdAt: new Date().toISOString()
      };
      setMessages(prev => [...prev, optimisticMsg]);
    }

    // Always use REST API for sending to guarantee authentication and reliability
    try {
      const res = await api.post<ChatMessage>('/chat/send-invoice', payload);
      const savedMsg = res.data;

      // Replace optimistic message with actual message from server
      if (type === 'INVOICE') {
        if (activeConversationRef.current?.id === conversationId) void fetchMessages(conversationId);
      } else {
        setMessages(prev => prev.some(m => m.id === savedMsg.id)
          ? prev.filter(m => m.id !== optimisticId)
          : prev.map(m => m.id === optimisticId ? savedMsg : m));
      }
    } catch (err) {
      showToast(apiErrorMessage(err, 'Gửi tin nhắn thất bại. Vui lòng thử lại.'), 'error');
      // Remove optimistic message if failed
      if (optimisticId) {
        setMessages(prev => prev.filter(m => m.id !== optimisticId));
      }
      return false;
    }

    // Refresh conversation list to show the new lastMessage
    fetchConversations();
    return true;
  };

  const startConversationWith = async (partnerId: number, roomId?: number) => {
    try {
      const res = await api.post('/chat/conversations/start', {
        receiverId: partnerId,
        roomId: roomId
      });
      const conv: Conversation = res.data;

      invalidatePendingChatRequests();
      // Fetch fresh conversations directly to avoid stale state
      const convRes = await api.get('/chat/conversations?t=' + new Date().getTime());
      const freshConversations = Array.isArray(convRes.data) ? convRes.data : [];
      setConversations(freshConversations);

      setIsChatOpen(true);
      setActiveConversation(conv);
      fetchMessages(conv.id);
      return conv;
    } catch (err) {
      console.error(err);
      return undefined;
    }
  };

  const deleteConversation = async (conversationId: number) => {
    try {
      await api.delete(`/chat/conversations/${conversationId}`);
      setConversations(prev => prev.filter(c => c.id !== conversationId));
      if (activeConversationRef.current && activeConversationRef.current.id === conversationId) {
        setActiveConversation(null);
      }
      showToast('Đã xóa cuộc hội thoại', 'success');
    } catch (err) {
      showToast(apiErrorMessage(err, 'Không thể xóa cuộc hội thoại.'), 'error');
    }
  };

  const unreadTotal = Array.isArray(conversations)
    ? conversations.reduce((acc, curr) => acc + (curr.unreadCount || 0), 0)
    : 0;

  return (
    <ChatContext.Provider value={{
      conversations,
      activeConversation,
      messages,
      isChatOpen,
      unreadTotal,
      openChat,
      closeChat,
      setActiveConversation,
      sendMessage,
      fetchConversations,
      fetchMessages,
      startConversationWith,
      deleteConversation
    }}>
      {children}
    </ChatContext.Provider>
  );
};
