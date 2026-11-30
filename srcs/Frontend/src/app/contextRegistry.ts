import { createContext } from 'react';
import { UserSummary } from '../lib/types';

export interface AuthContextValue {
  user: UserSummary | null;
  isAuthenticated: boolean;
  setSession: (accessToken: string, refreshToken: string, user: UserSummary) => void;
  logout: () => void;
}

export interface ThemeContextValue {
  theme: 'light' | 'dark';
  toggleTheme: () => void;
}

export interface WebSocketContextValue {
  connected: boolean;
  subscribe: (topic: string, handler: (payload: unknown) => void) => () => void;
}

export const AuthContext = createContext<AuthContextValue | undefined>(undefined);
export const ThemeContext = createContext<ThemeContextValue | undefined>(undefined);
export const WebSocketContext = createContext<WebSocketContextValue | undefined>(undefined);
