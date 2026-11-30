import React, { useContext, useState } from 'react';
import { UserSummary } from '../lib/types';
import { axiosClient } from '../lib/axiosClient';
import { AuthContext } from './contextRegistry';

function readStoredUser(): UserSummary | null {
  try {
    const raw = localStorage.getItem('qrwait_user');
    return raw ? (JSON.parse(raw) as UserSummary) : null;
  } catch {
    localStorage.removeItem('qrwait_user');
    return null;
  }
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<UserSummary | null>(readStoredUser);

  const setSession = (accessToken: string, refreshToken: string, nextUser: UserSummary) => {
    localStorage.setItem('qrwait_access_token', accessToken);
    localStorage.setItem('qrwait_refresh_token', refreshToken);
    localStorage.setItem('qrwait_user', JSON.stringify(nextUser));
    setUser(nextUser);
  };

  const logout = () => {
    const refreshToken = localStorage.getItem('qrwait_refresh_token');
    if (refreshToken) {
      axiosClient.post('/auth/logout', { refreshToken }).catch(() => undefined);
    }
    localStorage.removeItem('qrwait_access_token');
    localStorage.removeItem('qrwait_refresh_token');
    localStorage.removeItem('qrwait_user');
    setUser(null);
  };

  return (
    <AuthContext.Provider value={{ user, isAuthenticated: Boolean(user), setSession, logout }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
