import React, { createContext, useCallback, useContext, useEffect, useRef, useState } from 'react';
import { Client, IMessage, StompSubscription } from '@stomp/stompjs';
import SockJS from 'sockjs-client';

interface WebSocketContextValue {
  connected: boolean;
  subscribe: (topic: string, handler: (payload: unknown) => void) => () => void;
}

interface PendingEntry {
  topic: string;
  handler: (payload: unknown) => void;
  stompSub: StompSubscription | null;
}

const WebSocketContext = createContext<WebSocketContextValue | undefined>(undefined);

/**
 * Quan ly ket noi STOMP WebSocket voi auto-reconnect 3 giay (NFR-005)
 * va tu dong dang ky lai cac topic khi ket noi thanh cong.
 */
export function WebSocketProvider({ children }: { children: React.ReactNode }) {
  const [connected, setConnected] = useState(false);
  const clientRef = useRef<Client | null>(null);
  const entriesRef = useRef<Set<PendingEntry>>(new Set());

  const attachEntry = useCallback((client: Client, entry: PendingEntry) => {
    if (!client.connected || entry.stompSub) {
      return;
    }
    entry.stompSub = client.subscribe(entry.topic, (msg: IMessage) => {
      try {
        entry.handler(JSON.parse(msg.body));
      } catch {
        entry.handler(msg.body);
      }
    });
  }, []);

  useEffect(() => {
    const wsUrl = import.meta.env.VITE_WS_URL || 'http://localhost:8080/ws-qrwait';
    const client = new Client({
      webSocketFactory: () => new SockJS(wsUrl),
      reconnectDelay: 3000,
      onConnect: () => {
        setConnected(true);
        entriesRef.current.forEach((entry) => {
          entry.stompSub = null;
          attachEntry(client, entry);
        });
      },
      onDisconnect: () => setConnected(false),
      onWebSocketClose: () => {
        setConnected(false);
        entriesRef.current.forEach((entry) => {
          entry.stompSub = null;
        });
      },
    });
    client.activate();
    clientRef.current = client;

    return () => {
      entriesRef.current.forEach((entry) => {
        entry.stompSub?.unsubscribe();
        entry.stompSub = null;
      });
      client.deactivate();
      clientRef.current = null;
    };
  }, [attachEntry]);

  const subscribe = useCallback(
    (topic: string, handler: (payload: unknown) => void) => {
      const entry: PendingEntry = { topic, handler, stompSub: null };
      entriesRef.current.add(entry);
      const client = clientRef.current;
      if (client && client.connected) {
        attachEntry(client, entry);
      }
      return () => {
        entry.stompSub?.unsubscribe();
        entry.stompSub = null;
        entriesRef.current.delete(entry);
      };
    },
    [attachEntry],
  );

  return (
    <WebSocketContext.Provider value={{ connected, subscribe }}>
      {children}
    </WebSocketContext.Provider>
  );
}

export function useWebSocket() {
  const ctx = useContext(WebSocketContext);
  if (!ctx) throw new Error('useWebSocket must be used inside WebSocketProvider');
  return ctx;
}
