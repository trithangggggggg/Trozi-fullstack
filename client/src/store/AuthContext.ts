import { createContext, useContext, type Dispatch, type SetStateAction } from 'react';
import type { User } from '../types';

export interface Notification {
  id: number;
  title: string;
  content: string;
  link: string;
  isRead: boolean;
  createdAt: string;
}

export interface Toast {
  message: string;
  type: 'success' | 'error' | 'warning' | 'info';
}

export interface Registration {
  fullName: string;
  email: string;
  phoneNumber: string;
  password: string;
  role: 'TENANT' | 'LANDLORD';
}

interface AuthContextType {
  user: User | null;
  loading: boolean;
  login: (email: string, password: string, allowedRoles?: string[]) => Promise<void>;
  logout: () => void;
  performLogout: () => void;
  registerUser: (formData: Registration) => Promise<void>;
  verifyRegisterOtp: (email: string, otpCode: string) => Promise<void>;
  updateProfile: (
    fullName: string,
    phoneNumber: string,
    avatar: string | null,
    dob?: string,
    hktt?: string,
    idCardNumber?: string,
    idCardDate?: string,
    idCardPlace?: string,
    bankName?: string,
    bankAccountNumber?: string,
    bankAccountName?: string
  ) => Promise<void>;
  upgradeRole: () => Promise<void>;
  downgradeRole: () => Promise<void>;
  showToast: (message: string, type?: 'success' | 'error' | 'warning' | 'info') => void;
  toast: Toast | null;
  setUser: Dispatch<SetStateAction<User | null>>;
  notifications: Notification[];
  unreadCount: number;
  fetchNotifications: () => Promise<void>;
  markAsRead: (id: number) => Promise<void>;
  markAllAsRead: () => Promise<void>;
  deleteNotification: (id: number) => Promise<void>;
}

export const AuthContext = createContext<AuthContextType | undefined>(undefined);

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (context === undefined) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
};
