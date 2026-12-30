import { QueryClientProvider } from '@tanstack/react-query';
import { queryClient } from './apis/queryClient';
import { BrowserRouter } from 'react-router-dom';
import { AuthProvider } from './store/AuthProvider';
import { ChatProvider } from './store/ChatProvider';
import { ErrorBoundary } from './components/ErrorBoundary';
import { Header } from './components/Header/Header';
import { Footer } from './components/Footer/Footer';
import { lazy, Suspense } from 'react';
import { useAuth } from './store/AuthContext';
import { ScrollToTop } from './components/ScrollToTop';
import { AppRoutes } from './routes';
import './App.css';

const ChatWidget = lazy(() => import('./components/ChatWidget').then(m => ({ default: m.ChatWidget })));

function AccountChat() {
  const { user } = useAuth();
  return user ? <Suspense fallback={null}><ChatWidget key={user.id} user={user} /></Suspense> : null;
}

function App() {
  return (
    <ErrorBoundary>
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <ChatProvider>
            <BrowserRouter>
              <ScrollToTop />
              <Header />
              <AppRoutes />
              <AccountChat />
              <Footer />
            </BrowserRouter>
          </ChatProvider>
        </AuthProvider>
      </QueryClientProvider>
    </ErrorBoundary>
  );
}

export default App;
