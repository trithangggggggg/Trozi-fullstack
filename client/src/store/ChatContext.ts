import { createContext, useContext } from 'react';

export interface ChatMessage {
  id: number;
  conversationId: number;
  senderId: number;
  senderName: string;
  senderAvatar?: string | null;
  content: string;
  contactFiltered?: boolean;
  type: 'TEXT' | 'INVOICE';
  attachmentId: number | null;
  isRead: boolean;
  createdAt: string;
}

export interface Conversation {
  id: number;
  partnerId: number;
  partnerName: string;
  partnerAvatar: string;
  partnerRole: string;
  roomId: number | null;
  roomName: string | null;
  lastMessage: string;
  updatedAt: string;
  unreadCount: number;
}

interface ChatContextType {
  conversations: Conversation[];
  activeConversation: Conversation | null;
  messages: ChatMessage[];
  isChatOpen: boolean;
  unreadTotal: number;
  openChat: (conversationId?: number) => void;
  closeChat: () => void;
  setActiveConversation: (c: Conversation | null) => void;
  sendMessage: (receiverId: number, content: string, roomId?: number, type?: 'TEXT'|'INVOICE', attachmentId?: number, conversationId?: number) => Promise<boolean>;
  fetchConversations: () => void;
  fetchMessages: (conversationId: number) => void;
  startConversationWith: (partnerId: number, roomId?: number) => Promise<Conversation | undefined>;
  deleteConversation: (conversationId: number) => Promise<void>;
}

export const ChatContext = createContext<ChatContextType | undefined>(undefined);

export const useChat = () => {
  const context = useContext(ChatContext);
  if (!context) {
    throw new Error('useChat must be used within a ChatProvider');
  }
  return context;
};
