import axios, { AxiosError, InternalAxiosRequestConfig } from 'axios';
import { ApiErrorResponse, ApiResponse, AuthResponse } from './types';

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080';

export const axiosClient = axios.create({
  baseURL: `${API_BASE_URL}/api/v1`,
  headers: {
    'Content-Type': 'application/json',
  },
});

axiosClient.interceptors.request.use((config) => {
  const accessToken = localStorage.getItem('qrwait_access_token');
  if (accessToken) {
    config.headers.Authorization = `Bearer ${accessToken}`;
  }
  return config;
});

let refreshPromise: Promise<string> | null = null;

async function refreshAccessToken(): Promise<string> {
  const refreshToken = localStorage.getItem('qrwait_refresh_token');
  if (!refreshToken) {
    throw new Error('No refresh token available');
  }
  const res = await axios.post<ApiResponse<AuthResponse>>(`${API_BASE_URL}/api/v1/auth/refresh`, {
    refreshToken,
  });
  const auth = res.data.data;
  localStorage.setItem('qrwait_access_token', auth.accessToken);
  localStorage.setItem('qrwait_refresh_token', auth.refreshToken);
  localStorage.setItem('qrwait_user', JSON.stringify(auth.user));
  return auth.accessToken;
}

axiosClient.interceptors.response.use(
  (response) => response,
  async (error: AxiosError<ApiErrorResponse>) => {
    const originalRequest = error.config as (InternalAxiosRequestConfig & { _retry?: boolean }) | undefined;
    const url = originalRequest?.url || '';
    const isAuthEndpoint = url.includes('/auth/login') || url.includes('/auth/register') || url.includes('/auth/refresh');

    if (error.response?.status === 401 && originalRequest && !originalRequest._retry && !isAuthEndpoint) {
      originalRequest._retry = true;
      try {
        if (!refreshPromise) {
          refreshPromise = refreshAccessToken().finally(() => {
            refreshPromise = null;
          });
        }
        const nextToken = await refreshPromise;
        originalRequest.headers.Authorization = `Bearer ${nextToken}`;
        return axiosClient(originalRequest);
      } catch {
        localStorage.removeItem('qrwait_access_token');
        localStorage.removeItem('qrwait_refresh_token');
        localStorage.removeItem('qrwait_user');
      }
    }
    return Promise.reject(error);
  },
);

export function extractApiError(err: unknown): { errorCode?: string; message: string; details?: Record<string, unknown> } {
  if (axios.isAxiosError<ApiErrorResponse>(err) && err.response?.data) {
    const data = err.response.data;
    const fieldDetails =
      data.details && typeof data.details === 'object' && !('activeTicketId' in data.details) && !('distanceMeters' in data.details)
        ? Object.entries(data.details)
            .map(([k, v]) => `${k}: ${String(v)}`)
            .join(', ')
        : '';
    return {
      errorCode: data.errorCode,
      message: fieldDetails ? `${data.message} (${fieldDetails})` : data.message || 'Có lỗi xảy ra.',
      details: data.details,
    };
  }
  return { message: 'Không thể kết nối tới máy chủ Backend (localhost:8080).' };
}
