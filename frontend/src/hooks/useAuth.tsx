import { useQueryClient } from '@tanstack/react-query';
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useState,
} from 'react';
import type { ReactNode } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router-dom';
import {
  refreshAccessToken,
  registerAuthHandlers,
  setAccessToken,
} from '../api/client';
import { authApi } from '../api/endpoints';
import type { UserDto, UserRole } from '../api/types';
import { Modal } from '../components/Modal';

interface AuthContextValue {
  user: UserDto | null;
  initializing: boolean;
  sessionExpired: boolean;
  login: (email: string, password: string) => Promise<UserDto>;
  logout: () => Promise<void>;
  dismissSessionExpired: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserDto | null>(null);
  const [initializing, setInitializing] = useState(true);
  const [sessionExpired, setSessionExpired] = useState(false);
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  useEffect(() => {
    registerAuthHandlers({
      onSessionExpired: () => {
        setUser(null);
        setSessionExpired(true);
      },
      onForbidden: () => {
        navigate('/403', { replace: true });
      },
    });
  }, [navigate]);

  useEffect(() => {
    let active = true;
    (async () => {
      try {
        const refreshed = await refreshAccessToken(false);
        if (active && refreshed?.user) {
          setUser(refreshed.user);
        }
      } finally {
        if (active) {
          setInitializing(false);
        }
      }
    })();
    return () => {
      active = false;
    };
  }, []);

  const login = useCallback(async (email: string, password: string): Promise<UserDto> => {
    const res = await authApi.login(email, password);
    setAccessToken(res.accessToken);
    setSessionExpired(false);
    setUser(res.user);
    return res.user;
  }, []);

  const logout = useCallback(async (): Promise<void> => {
    try {
      await authApi.logout();
    } finally {
      setAccessToken(null);
      setSessionExpired(false);
      setUser(null);
      queryClient.clear();
      navigate('/login', { replace: true });
    }
  }, [navigate, queryClient]);

  const dismissSessionExpired = useCallback(() => {
    setSessionExpired(false);
    setAccessToken(null);
    setUser(null);
    queryClient.clear();
    navigate('/login', { replace: true });
  }, [navigate, queryClient]);

  return (
    <AuthContext.Provider
      value={{ user, initializing, sessionExpired, login, logout, dismissSessionExpired }}
    >
      {children}
      <Modal
        open={sessionExpired}
        title="Your session has expired"
        onClose={dismissSessionExpired}
        onConfirm={dismissSessionExpired}
        confirmLabel="Log in"
        closeDisabled
      >
        <p className="text-muted">
          Your session timed out for security. Log in again to continue.
        </p>
      </Modal>
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside AuthProvider.');
  }
  return ctx;
}

export function ProtectedRoute({
  allowedRoles,
  children,
}: {
  allowedRoles?: UserRole[];
  children: ReactNode;
}) {
  const { user, initializing } = useAuth();
  const location = useLocation();

  if (initializing) {
    return (
      <main className="page-content" aria-busy="true">
        <div className="card stack">
          <div className="skeleton" style={{ width: '240px', height: '24px' }} />
          <div className="skeleton" style={{ width: '100%', height: '160px' }} />
        </div>
      </main>
    );
  }

  if (!user) {
    return <Navigate to="/login" replace state={{ from: `${location.pathname}${location.search}` }} />;
  }

  if (allowedRoles && !allowedRoles.includes(user.role)) {
    return <Navigate to="/403" replace />;
  }

  return <>{children}</>;
}

export function PublicOnlyRoute({ children }: { children: ReactNode }) {
  const { user, initializing } = useAuth();
  if (initializing) {
    return null;
  }
  if (user) {
    return <Navigate to="/" replace />;
  }
  return <>{children}</>;
}
