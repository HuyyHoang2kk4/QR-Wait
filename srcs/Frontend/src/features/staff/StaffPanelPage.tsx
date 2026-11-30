import React, { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  UserPlus,
  Play,
  BellRing,
  UserX,
  CheckCircle2,
  ArrowLeftRight,
  SkipForward,
  Megaphone,
  ArrowRight,
  Clock,
  RotateCcw,
  Store,
  X,
  LayoutDashboard,
} from 'lucide-react';
import { ThemeToggle } from '../../components/ui/ThemeToggle';
import { TicketBadge } from '../../components/ui/TicketBadge';
import { useAuth } from '../../app/AuthContext';
import { useWebSocket } from '../../app/WebSocketProvider';
import { axiosClient, extractApiError } from '../../lib/axiosClient';
import { useBranchSelection } from '../../lib/useBranchSelection';
import { ApiResponse, CounterDto, QueueDto, StaffQueueStateDto, TicketStaffDto } from '../../lib/types';

/**
 * SCR-05: Bang dieu khien Nhan vien 1 cham (FR-024..030, FR-032)
 * Dong ho 2 phut chi bao truc quan, KHONG khoa thao tac Vang mat / Goi tiep theo (BRL-011).
 */
export function StaffPanelPage() {
  const { user, logout } = useAuth();
  const { connected, subscribe } = useWebSocket();
  const { branches, selectedBranchId, setSelectedBranchId } = useBranchSelection();

  const [queues, setQueues] = useState<QueueDto[]>([]);
  const [counters, setCounters] = useState<CounterDto[]>([]);
  const [selectedQueueId, setSelectedQueueId] = useState('');
  const [selectedCounterId, setSelectedCounterId] = useState('');
  const [state, setState] = useState<StaffQueueStateDto | null>(null);
  const [activeTab, setActiveTab] = useState<'waiting' | 'noshow'>('waiting');
  const [feedback, setFeedback] = useState<string | null>(null);
  const [busyAction, setBusyAction] = useState(false);

  const [walkinOpen, setWalkinOpen] = useState(false);
  const [transferOpen, setTransferOpen] = useState(false);
  const [targetCounterId, setTargetCounterId] = useState('');
  const [targetQueueId, setTargetQueueId] = useState('');
  const [transferReason, setTransferReason] = useState('');
  const [elapsedCallSec, setElapsedCallSec] = useState(0);

  useEffect(() => {
    if (!selectedBranchId) {
      setQueues([]);
      setCounters([]);
      return;
    }
    Promise.all([
      axiosClient.get<ApiResponse<QueueDto[]>>(`/branches/${selectedBranchId}/queues`),
      axiosClient.get<ApiResponse<CounterDto[]>>(`/branches/${selectedBranchId}/counters`),
    ])
      .then(([qRes, cRes]) => {
        const qList = qRes.data.data;
        const cList = cRes.data.data.filter((c) => c.isActive);
        setQueues(qList);
        setCounters(cList);
        setSelectedQueueId((prev) => (qList.some((q) => q.id === prev) ? prev : qList[0]?.id || ''));
        setSelectedCounterId((prev) => (cList.some((c) => c.id === prev) ? prev : cList[0]?.id || ''));
      })
      .catch(() => undefined);
  }, [selectedBranchId]);

  const loadState = useCallback(async () => {
    if (!selectedQueueId) {
      setState(null);
      return;
    }
    const res = await axiosClient.get<ApiResponse<StaffQueueStateDto>>(`/staff/queues/${selectedQueueId}/state`, {
      params: selectedCounterId ? { counterId: selectedCounterId } : undefined,
    });
    setState(res.data.data);
  }, [selectedQueueId, selectedCounterId]);

  useEffect(() => {
    loadState().catch(() => undefined);
  }, [loadState]);

  useEffect(() => {
    if (!selectedBranchId) return;
    return subscribe(`/topic/staff/${selectedBranchId}`, (payload) => {
      const msg = payload as { type?: string; revokedUserId?: string } | null;
      if (msg?.type === 'STAFF_USER_REVOKED' && msg.revokedUserId === user?.id) {
        logout();
        return;
      }
      loadState().catch(() => undefined);
    });
  }, [selectedBranchId, subscribe, loadState, user?.id, logout]);

  const currentTicket: TicketStaffDto | null = state?.currentCounterTicket ?? null;
  const waitingList = state?.waitingList ?? [];
  const noshowList = state?.noshowList ?? [];

  useEffect(() => {
    if (!currentTicket?.calledAt || currentTicket.status !== 'CALLED') {
      setElapsedCallSec(0);
      return;
    }
    const updateTimer = () => {
      const diff = Math.max(0, Math.floor((Date.now() - new Date(currentTicket.calledAt!).getTime()) / 1000));
      setElapsedCallSec(diff);
    };
    updateTimer();
    const id = setInterval(updateTimer, 1000);
    return () => clearInterval(id);
  }, [currentTicket]);

  const remainingTwoMin = Math.max(0, 120 - elapsedCallSec);
  const isOverTwoMin = elapsedCallSec >= 120;
  const timerFormatted = `${String(Math.floor(remainingTwoMin / 60)).padStart(2, '0')}:${String(
    remainingTwoMin % 60,
  ).padStart(2, '0')}`;

  const nextWaiting = waitingList[0] ?? null;
  const selectedCounter = counters.find((c) => c.id === selectedCounterId) ?? null;

  const runAction = async (fn: () => Promise<unknown>) => {
    setFeedback(null);
    setBusyAction(true);
    try {
      await fn();
      await loadState();
    } catch (err) {
      setFeedback(extractApiError(err).message);
    } finally {
      setBusyAction(false);
    }
  };

  const handleCallNext = () => {
    if (!selectedQueueId || !selectedCounterId) {
      setFeedback('Vui lòng chọn Hàng chờ và Quầy phục vụ trước khi gọi.');
      return;
    }
    return runAction(() =>
      axiosClient.post(`/staff/queues/${selectedQueueId}/call-next`, { counterId: selectedCounterId }),
    );
  };

  const handleTicketAction = (
    ticket: TicketStaffDto,
    action: 'serve' | 'recall' | 'noshow' | 'complete' | 'restore',
  ) =>
    runAction(() =>
      axiosClient.post(`/staff/tickets/${ticket.id}/${action}`, { version: ticket.version }),
    );

  const openTransferModal = () => {
    setTargetCounterId(counters.find((c) => c.id !== selectedCounterId)?.id || '');
    setTargetQueueId('');
    setTransferReason('');
    setTransferOpen(true);
  };

  const handleTransferSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!currentTicket) return;
    runAction(async () => {
      await axiosClient.post(`/staff/tickets/${currentTicket.id}/transfer`, {
        targetCounterId: targetCounterId || null,
        targetQueueId: targetQueueId || null,
        reason: transferReason.trim() || null,
        version: currentTicket.version,
      });
      setTransferOpen(false);
    });
  };

  return (
    <div className="min-h-screen bg-[#F9FAFB] dark:bg-[#0F172A] text-gray-900 dark:text-slate-100 flex flex-col">
      <header className="sticky top-0 z-40 h-14 bg-white dark:bg-slate-900 border-b border-gray-200 dark:border-slate-800 px-4 sm:px-6 flex items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <div className="flex items-center gap-2">
            <div className="w-7 h-7 rounded-md bg-indigo-600 flex items-center justify-center text-white font-mono font-bold text-sm">
              Q
            </div>
            <span className="font-bold text-sm tracking-tight hidden sm:inline">QR-Wait</span>
          </div>
          {user?.role !== 'STAFF' && (
            <Link
              to="/dashboard"
              className="inline-flex items-center gap-1.5 text-xs font-medium text-gray-500 hover:text-gray-900 dark:hover:text-white px-2.5 py-1 rounded-md hover:bg-gray-100 dark:hover:bg-slate-800"
            >
              <LayoutDashboard className="h-3.5 w-3.5" />
              <span>Dashboard</span>
            </Link>
          )}
        </div>

        <div className="flex items-center gap-2">
          <select
            value={selectedBranchId}
            onChange={(e) => setSelectedBranchId(e.target.value)}
            className="h-8 px-2 rounded-md border border-gray-200 dark:border-slate-700 bg-gray-50 dark:bg-slate-800 text-xs font-medium"
          >
            {branches.map((b) => (
              <option key={b.id} value={b.id}>
                {b.name}
              </option>
            ))}
          </select>

          <select
            value={selectedQueueId}
            onChange={(e) => setSelectedQueueId(e.target.value)}
            className="h-8 px-2 rounded-md border border-gray-200 dark:border-slate-700 bg-gray-50 dark:bg-slate-800 text-xs font-medium"
          >
            {queues.length === 0 ? (
              <option value="">Chưa có hàng chờ</option>
            ) : (
              queues.map((q) => (
                <option key={q.id} value={q.id}>
                  [{q.prefix}] {q.name}
                </option>
              ))
            )}
          </select>

          <div className="flex items-center gap-1.5 bg-gray-50 dark:bg-slate-800 border border-gray-200 dark:border-slate-700 px-2 py-1 rounded-md text-xs font-medium">
            <Store className="h-3.5 w-3.5 text-indigo-600" />
            <select
              value={selectedCounterId}
              onChange={(e) => setSelectedCounterId(e.target.value)}
              className="bg-transparent focus:outline-none text-xs font-medium"
            >
              {counters.length === 0 ? (
                <option value="">Chưa có quầy</option>
              ) : (
                counters.map((c) => (
                  <option key={c.id} value={c.id} className="bg-white dark:bg-slate-900">
                    {c.name}
                  </option>
                ))
              )}
            </select>
          </div>
          <ThemeToggle />
        </div>
      </header>

      <main className="flex-1 max-w-6xl w-full mx-auto px-4 sm:px-6 py-6 pb-28 flex flex-col gap-6">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
          <div>
            <div className="flex items-center gap-2">
              <h1 className="text-base font-semibold tracking-tight">
                {state?.queueName || 'Chưa chọn hàng chờ'}
              </h1>
              <span className="inline-flex items-center gap-1.5 px-2 py-0.5 rounded text-[11px] font-medium bg-slate-100 dark:bg-slate-800 text-slate-600 dark:text-slate-300">
                <span className={`w-1.5 h-1.5 rounded-full ${connected ? 'bg-emerald-500' : 'bg-amber-500'}`} />
                {connected ? 'Đang đồng bộ realtime' : 'Đang kết nối lại...'}
              </span>
            </div>
            <p className="text-xs text-gray-500 mt-0.5">
              {selectedCounter?.name || 'Vui lòng chọn quầy trực'} • {waitingList.length} nhóm đang đợi
            </p>
          </div>

          <button
            type="button"
            onClick={() => setWalkinOpen(true)}
            className="h-9 px-3.5 rounded-lg bg-white dark:bg-slate-900 border border-gray-200 dark:border-slate-700 hover:bg-gray-50 dark:hover:bg-slate-800 text-xs font-semibold flex items-center gap-2 shadow-xs transition-colors self-start sm:self-auto"
          >
            <UserPlus className="h-4 w-4 text-gray-500" />
            <span>+ Thêm khách (Walk-in)</span>
          </button>
        </div>

        {feedback && (
          <div className="rounded-xl border border-rose-200 dark:border-rose-800 bg-rose-50 dark:bg-rose-950/40 px-4 py-3 text-xs font-medium text-rose-700 dark:text-rose-300">
            {feedback}
          </div>
        )}

        <section className="bg-white dark:bg-slate-900 border border-gray-200 dark:border-slate-800 rounded-xl p-5 sm:p-6 shadow-xs">
          {currentTicket ? (
            <>
              <div className="flex flex-col lg:flex-row lg:items-center justify-between gap-6 pb-5 border-b border-gray-100 dark:border-slate-800">
                <div className="flex flex-col sm:flex-row sm:items-center gap-6">
                  <div className="flex flex-col min-w-[140px]">
                    <span className="text-[11px] font-semibold tracking-wider uppercase text-indigo-600">
                      {currentTicket.status === 'SERVING' ? 'Đang phục vụ' : 'Đang gọi số'}
                    </span>
                    <div className="mt-1">
                      <TicketBadge ticketNumber={currentTicket.ticketNumber} size="xl" />
                    </div>
                  </div>
                  <div className="hidden sm:block h-14 w-px bg-gray-200 dark:bg-slate-700" />
                  <div className="flex flex-col gap-1.5">
                    <div className="flex items-center gap-2">
                      <span className="text-lg font-bold">{currentTicket.displayName}</span>
                      <span className="text-xs text-gray-400">•</span>
                      <span className="text-xs font-medium text-gray-600 dark:text-slate-300">
                        Nhóm {currentTicket.partySize} người
                      </span>
                    </div>
                    {currentTicket.notes && (
                      <span className="inline-flex w-fit items-center text-amber-700 bg-amber-50 border border-amber-200 px-2 py-0.5 rounded text-[11px] font-medium">
                        {currentTicket.notes}
                      </span>
                    )}
                  </div>
                </div>

                <div className="flex sm:flex-col items-start sm:items-end gap-2">
                  {currentTicket.isAcknowledged && (
                    <div className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-emerald-50 border border-emerald-200 text-emerald-700 text-xs font-medium">
                      <span className="w-2 h-2 rounded-full bg-emerald-500 animate-pulse" />
                      <span>Khách báo đã tới</span>
                    </div>
                  )}
                  {currentTicket.status === 'CALLED' && (
                    <div
                      className={`text-xs font-medium ${
                        isOverTwoMin ? 'text-rose-600 font-semibold' : 'text-gray-500'
                      }`}
                    >
                      {isOverTwoMin ? 'Đã quá 2 phút chưa thấy khách' : 'Đang chờ ra quầy:'}{' '}
                      <span className="font-mono font-semibold">{timerFormatted}</span> / 02:00
                    </div>
                  )}
                </div>
              </div>

              <div className="pt-4 flex flex-wrap items-center gap-2.5">
                {currentTicket.status === 'CALLED' && (
                  <>
                    <button
                      type="button"
                      disabled={busyAction}
                      onClick={() => handleTicketAction(currentTicket, 'serve')}
                      className="flex-1 sm:flex-initial h-10 px-5 rounded-lg bg-indigo-600 hover:bg-indigo-700 text-white font-semibold text-xs tracking-wide flex items-center justify-center gap-2 disabled:opacity-50"
                    >
                      <Play className="h-4 w-4" />
                      <span>BẮT ĐẦU PHỤC VỤ</span>
                    </button>
                    <button
                      type="button"
                      disabled={busyAction || currentTicket.recallCount >= 3}
                      onClick={() => handleTicketAction(currentTicket, 'recall')}
                      className="h-10 px-4 rounded-lg bg-white dark:bg-slate-800 border border-gray-200 dark:border-slate-700 text-xs font-medium flex items-center gap-2 disabled:opacity-50"
                    >
                      <BellRing className="h-4 w-4 text-gray-500" />
                      <span>Gọi lại ({currentTicket.recallCount}/3)</span>
                    </button>
                    <button
                      type="button"
                      disabled={busyAction}
                      onClick={() => handleTicketAction(currentTicket, 'noshow')}
                      className="h-10 px-4 rounded-lg bg-white dark:bg-slate-800 border border-rose-200 dark:border-rose-800 text-rose-700 dark:text-rose-400 text-xs font-medium flex items-center gap-2 disabled:opacity-50"
                    >
                      <UserX className="h-4 w-4" />
                      <span>Vắng mặt</span>
                    </button>
                  </>
                )}

                {currentTicket.status === 'SERVING' && (
                  <button
                    type="button"
                    disabled={busyAction}
                    onClick={() => handleTicketAction(currentTicket, 'complete')}
                    className="h-10 px-5 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-semibold flex items-center gap-2 disabled:opacity-50"
                  >
                    <CheckCircle2 className="h-4 w-4" />
                    <span>Hoàn tất phục vụ</span>
                  </button>
                )}

                <button
                  type="button"
                  title="Chuyển sang quầy hoặc hàng chờ khác"
                  onClick={openTransferModal}
                  className="w-10 h-10 rounded-lg bg-white dark:bg-slate-800 border border-gray-200 dark:border-slate-700 text-gray-500 flex items-center justify-center ml-auto hover:bg-gray-50 dark:hover:bg-slate-700"
                >
                  <ArrowLeftRight className="h-4 w-4" />
                </button>
              </div>
            </>
          ) : (
            <div className="py-6 text-center space-y-2">
              <div className="text-xs font-semibold uppercase tracking-wider text-slate-400">
                Trạng thái Quầy trực
              </div>
              <p className="text-sm font-semibold text-slate-700 dark:text-slate-200">
                Hiện tại chưa có khách hàng đang gọi hoặc đang phục vụ tại quầy này
              </p>
              <p className="text-xs text-slate-500">
                Bấm nút <strong>"GỌI TIẾP THEO"</strong> ở thanh dưới cùng để mời lượt vé kế tiếp theo thứ tự FIFO.
              </p>
            </div>
          )}
        </section>

        <section className="bg-white dark:bg-slate-900 border border-gray-200 dark:border-slate-800 rounded-xl overflow-hidden shadow-xs">
          <div className="px-5 pt-3.5 border-b border-gray-200 dark:border-slate-800 flex items-center justify-between flex-wrap gap-2">
            <div className="flex items-center gap-6">
              <button
                type="button"
                onClick={() => setActiveTab('waiting')}
                className={`pb-3 text-xs font-semibold border-b-2 flex items-center gap-2 transition-colors ${
                  activeTab === 'waiting'
                    ? 'text-indigo-600 border-indigo-600'
                    : 'text-gray-500 border-transparent hover:text-gray-800'
                }`}
              >
                <span>Đang chờ</span>
                <span className="px-1.5 py-0.5 rounded-full bg-indigo-50 dark:bg-indigo-950 text-indigo-700 dark:text-indigo-300 text-[11px] font-bold">
                  {waitingList.length}
                </span>
              </button>
              <button
                type="button"
                onClick={() => setActiveTab('noshow')}
                className={`pb-3 text-xs font-semibold border-b-2 flex items-center gap-2 transition-colors ${
                  activeTab === 'noshow'
                    ? 'text-indigo-600 border-indigo-600'
                    : 'text-gray-500 border-transparent hover:text-gray-800'
                }`}
              >
                <span>Vắng mặt 15p</span>
                <span className="px-1.5 py-0.5 rounded-full bg-gray-100 dark:bg-slate-800 text-gray-600 dark:text-slate-300 text-[11px] font-medium">
                  {noshowList.length}
                </span>
              </button>
            </div>
            <div className="pb-3 flex items-center gap-1.5 text-xs text-gray-400">
              <span className="w-1.5 h-1.5 rounded-full bg-emerald-500" />
              <span>Đồng bộ thời gian thực</span>
            </div>
          </div>

          {activeTab === 'waiting' ? (
            waitingList.length > 0 ? (
              <div className="divide-y divide-gray-100 dark:divide-slate-800">
                {waitingList.map((item) => (
                  <div
                    key={item.id}
                    className="px-5 py-3 flex items-center justify-between gap-3 hover:bg-gray-50/70 dark:hover:bg-slate-800/40"
                  >
                    <div className="flex items-center gap-4">
                      <div className="min-w-[96px] whitespace-nowrap font-mono font-bold text-sm bg-gray-100 dark:bg-slate-800 border border-gray-200 dark:border-slate-700 px-2.5 py-1.5 rounded-md text-center">
                        #{item.ticketNumber.replace(/^#/, '')}
                      </div>
                      <div>
                        <div className="flex items-center gap-2">
                          <span className="text-xs font-semibold">{item.displayName}</span>
                          <span className="text-xs text-gray-500">• {item.partySize} người</span>
                          {item.isRestored && (
                            <span className="px-1.5 py-0.5 rounded text-[10px] font-semibold bg-amber-100 text-amber-800">
                              Ưu tiên phục hồi
                            </span>
                          )}
                        </div>
                        {item.notes && <div className="text-[11px] text-gray-500 mt-0.5">{item.notes}</div>}
                      </div>
                    </div>
                  </div>
                ))}
              </div>
            ) : (
              <div className="py-10 text-center text-xs text-slate-400 flex flex-col items-center gap-2">
                <Clock className="h-7 w-7 opacity-40" />
                <span>Hiện không có khách nào đang chờ trong hàng đợi</span>
              </div>
            )
          ) : noshowList.length > 0 ? (
            <div className="divide-y divide-gray-100 dark:divide-slate-800">
              {noshowList.map((item) => (
                <div key={item.id} className="px-5 py-3 flex items-center justify-between gap-3">
                  <div className="flex items-center gap-4">
                    <div className="min-w-[96px] whitespace-nowrap font-mono font-bold text-sm bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-800 px-2.5 py-1.5 rounded-md text-center">
                      #{item.ticketNumber.replace(/^#/, '')}
                    </div>
                    <div className="text-xs font-semibold">
                      {item.displayName} • {item.partySize} người
                    </div>
                  </div>
                  <button
                    type="button"
                    disabled={busyAction}
                    onClick={() => handleTicketAction(item, 'restore')}
                    className="h-8 px-3.5 rounded-md border border-gray-200 dark:border-slate-700 text-xs font-medium flex items-center gap-1 hover:bg-gray-50 dark:hover:bg-slate-800"
                  >
                    <RotateCcw className="h-3.5 w-3.5" />
                    <span>Phục hồi vé</span>
                  </button>
                </div>
              ))}
            </div>
          ) : (
            <div className="py-10 text-center text-xs text-slate-400">
              Không có vé nào đang trong thời gian ân hạn 15 phút
            </div>
          )}
        </section>
      </main>

      <aside className="fixed bottom-0 left-0 right-0 z-40 bg-white/95 dark:bg-slate-900/95 backdrop-blur border-t border-gray-200 dark:border-slate-800 px-4 sm:px-6 py-2.5">
        <div className="max-w-6xl mx-auto flex items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <div className="w-8 h-8 rounded-md bg-gray-100 dark:bg-slate-800 border border-gray-200 dark:border-slate-700 flex items-center justify-center text-gray-600 dark:text-slate-300">
              <SkipForward className="h-4 w-4" />
            </div>
            <div>
              <span className="text-[10px] uppercase font-semibold text-gray-400 tracking-wider block">
                Kế tiếp trong hàng
              </span>
              <div className="text-xs font-semibold flex items-center gap-1.5">
                {nextWaiting ? (
                  <>
                    <span className="font-mono text-indigo-600 font-bold whitespace-nowrap">
                      #{nextWaiting.ticketNumber.replace(/^#/, '')}
                    </span>
                    <span>•</span>
                    <span>{nextWaiting.displayName}</span>
                  </>
                ) : (
                  <span className="text-gray-400 font-normal">Chưa có khách kế tiếp</span>
                )}
              </div>
            </div>
          </div>

          <button
            type="button"
            disabled={busyAction || !nextWaiting || !selectedCounterId}
            onClick={handleCallNext}
            className="h-11 px-6 rounded-lg bg-indigo-600 hover:bg-indigo-700 text-white font-semibold text-xs tracking-wide uppercase transition-all shadow-xs flex items-center gap-2 whitespace-nowrap disabled:opacity-50"
          >
            <Megaphone className="h-4 w-4" />
            <span>{nextWaiting ? `GỌI TIẾP THEO (#${nextWaiting.ticketNumber})` : 'GỌI TIẾP THEO'}</span>
            <ArrowRight className="h-4 w-4" />
          </button>
        </div>
      </aside>

      {transferOpen && currentTicket && (
        <div className="fixed inset-0 z-50 bg-slate-900/40 flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-xl border border-gray-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-5 shadow-xl">
            <div className="flex items-center justify-between mb-4">
              <h2 className="text-sm font-semibold">Điều chuyển vé #{currentTicket.ticketNumber}</h2>
              <button type="button" onClick={() => setTransferOpen(false)} className="text-gray-400">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleTransferSubmit} className="space-y-3">
              <div>
                <label className="block text-xs font-medium mb-1">Chuyển sang Quầy khác</label>
                <select
                  value={targetCounterId}
                  onChange={(e) => {
                    setTargetCounterId(e.target.value);
                    if (e.target.value) setTargetQueueId('');
                  }}
                  className="w-full h-9 px-2.5 rounded-md border border-gray-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-xs"
                >
                  <option value="">-- Không đổi quầy --</option>
                  {counters.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium mb-1">Hoặc chuyển sang Hàng chờ khác</label>
                <select
                  value={targetQueueId}
                  onChange={(e) => {
                    setTargetQueueId(e.target.value);
                    if (e.target.value) setTargetCounterId('');
                  }}
                  className="w-full h-9 px-2.5 rounded-md border border-gray-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-xs"
                >
                  <option value="">-- Không đổi hàng chờ --</option>
                  {queues
                    .filter((q) => q.id !== selectedQueueId)
                    .map((q) => (
                      <option key={q.id} value={q.id}>
                        [{q.prefix}] {q.name}
                      </option>
                    ))}
                </select>
              </div>
              <div>
                <label className="block text-xs font-medium mb-1">Lý do chuyển</label>
                <input
                  type="text"
                  value={transferReason}
                  onChange={(e) => setTransferReason(e.target.value)}
                  placeholder="Khách đổi quầy / đi thêm người..."
                  className="w-full h-9 px-3 rounded-md border border-gray-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-xs"
                />
              </div>
              <div className="pt-2 flex gap-2">
                <button
                  type="button"
                  onClick={() => setTransferOpen(false)}
                  className="flex-1 h-9 rounded-md border border-gray-200 dark:border-slate-700 text-xs font-medium"
                >
                  Hủy
                </button>
                <button type="submit" className="flex-1 h-9 rounded-md bg-indigo-600 text-white text-xs font-semibold">
                  Xác nhận chuyển
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {walkinOpen && (
        <div className="fixed inset-0 z-50 bg-slate-900/40 flex items-center justify-center p-4">
          <div className="w-full max-w-sm rounded-xl border border-gray-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-5 shadow-xl space-y-3">
            <div className="flex items-center justify-between">
              <div className="flex items-center gap-2">
                <UserPlus className="h-4 w-4 text-indigo-600" />
                <h2 className="text-sm font-semibold">Thêm khách Walk-in (M9)</h2>
              </div>
              <button type="button" onClick={() => setWalkinOpen(false)} className="text-gray-400">
                <X className="h-4 w-4" />
              </button>
            </div>
            <p className="text-xs text-slate-500 leading-relaxed">
              Tính năng tạo vé Walk-in thủ công thuộc phân hệ <strong>M9</strong> (hiện hệ thống đang mở hoàn chỉnh từ M1 đến M7).
            </p>
            <button
              type="button"
              onClick={() => setWalkinOpen(false)}
              className="w-full h-9 rounded-md bg-indigo-600 text-white text-xs font-semibold"
            >
              Đã hiểu
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
