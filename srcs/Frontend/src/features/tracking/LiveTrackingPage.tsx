import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  QrCode,
  Hourglass,
  Users,
  Clock,
  Check,
  Info,
  XCircle,
  BellRing,
  Store,
  Footprints,
  AlertTriangle,
  QrCode as QrScannerIcon,
  ShieldCheck,
  CheckCircle2,
} from 'lucide-react';
import { ThemeToggle } from '../../components/ui/ThemeToggle';
import { TicketBadge } from '../../components/ui/TicketBadge';
import { useWebSocket } from '../../app/WebSocketProvider';
import { axiosClient, extractApiError } from '../../lib/axiosClient';
import { getOrCreateDeviceToken } from '../../lib/deviceToken';
import { ApiResponse, TicketDetailDto } from '../../lib/types';

function playAlertBeep() {
  try {
    const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    const ctx = new AudioCtx();
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.setValueAtTime(880, ctx.currentTime);
    gain.gain.setValueAtTime(0.15, ctx.currentTime);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start();
    osc.stop(ctx.currentTime + 0.25);
  } catch {
    // Browser autoplay policy may block until user interaction
  }
}

/**
 * SCR-07 (a/b/c/d): Man hinh Ve cho Truc tiep cua Khach hang (FR-020..023, FR-031)
 */
export function LiveTrackingPage() {
  const { ticketId } = useParams<{ ticketId: string }>();
  const { connected, subscribe } = useWebSocket();

  const [ticket, setTicket] = useState<TicketDetailDto | null>(null);
  const [loading, setLoading] = useState(true);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [showCancelModal, setShowCancelModal] = useState(false);
  const [remainingSeconds, setRemainingSeconds] = useState(0);
  const [actionLoading, setActionLoading] = useState(false);
  const prevStatusRef = useRef<string | null>(null);

  const loadTicket = useCallback(async () => {
    if (!ticketId) return;
    try {
      const res = await axiosClient.get<ApiResponse<TicketDetailDto>>(`/public/tickets/${ticketId}`, {
        headers: { 'X-Device-Token': getOrCreateDeviceToken() },
      });
      const data = res.data.data;
      if (prevStatusRef.current && prevStatusRef.current !== 'CALLED' && data.status === 'CALLED') {
        playAlertBeep();
        navigator.vibrate?.([200, 100, 200]);
      }
      prevStatusRef.current = data.status;
      setTicket(data);
      setErrorMsg(null);
    } catch (err) {
      setErrorMsg(extractApiError(err).message);
    } finally {
      setLoading(false);
    }
  }, [ticketId]);

  useEffect(() => {
    loadTicket().catch(() => undefined);
  }, [loadTicket]);

  useEffect(() => {
    if (!ticketId) return;
    return subscribe(`/topic/ticket/${ticketId}`, () => {
      loadTicket().catch(() => undefined);
    });
  }, [ticketId, subscribe, loadTicket]);

  useEffect(() => {
    if (!ticket?.queueId) return;
    return subscribe(`/topic/queue/${ticket.queueId}`, () => {
      loadTicket().catch(() => undefined);
    });
  }, [ticket?.queueId, subscribe, loadTicket]);

  useEffect(() => {
    if (!ticket || ticket.status !== 'NO_SHOW' || !ticket.cancelScheduledAt) {
      setRemainingSeconds(0);
      return;
    }
    const serverOffsetMs = new Date(ticket.serverNow).getTime() - Date.now();
    const targetMs = new Date(ticket.cancelScheduledAt).getTime();

    const updateCountdown = () => {
      const serverNowApprox = Date.now() + serverOffsetMs;
      const diffSec = Math.max(0, Math.floor((targetMs - serverNowApprox) / 1000));
      setRemainingSeconds(diffSec);
    };
    updateCountdown();
    const id = setInterval(updateCountdown, 1000);
    return () => clearInterval(id);
  }, [ticket]);

  const handleAckArrival = async () => {
    if (!ticketId) return;
    setActionLoading(true);
    try {
      const res = await axiosClient.post<ApiResponse<TicketDetailDto>>(
        `/public/tickets/${ticketId}/ack`,
        {},
        { headers: { 'X-Device-Token': getOrCreateDeviceToken() } },
      );
      setTicket(res.data.data);
    } catch (err) {
      setErrorMsg(extractApiError(err).message);
    } finally {
      setActionLoading(false);
    }
  };

  const handleConfirmCancel = async () => {
    if (!ticketId) return;
    setActionLoading(true);
    try {
      const res = await axiosClient.post<ApiResponse<TicketDetailDto>>(
        `/public/tickets/${ticketId}/cancel`,
        { reason: 'Khach tu huy tren web' },
        { headers: { 'X-Device-Token': getOrCreateDeviceToken() } },
      );
      setTicket(res.data.data);
      setShowCancelModal(false);
    } catch (err) {
      setErrorMsg(extractApiError(err).message);
    } finally {
      setActionLoading(false);
    }
  };

  const renderBody = (t: TicketDetailDto) => {
    if (t.status === 'CALLED') {
      return (
        <section className="relative overflow-hidden rounded-2xl bg-gradient-to-br from-emerald-500 to-emerald-600 text-white shadow-lg px-5 py-7 flex flex-col items-center text-center gap-5">
          <div className="w-16 h-16 rounded-full bg-white/25 flex items-center justify-center">
            <BellRing className="h-8 w-8 animate-bounce" />
          </div>
          <div>
            <h1 className="font-display font-black text-3xl tracking-tight">TỚI LƯỢT BẠN!</h1>
            <p className="text-sm text-white/90 mt-1">Đã đến lượt phục vụ của bạn</p>
          </div>
          <div className="w-full rounded-xl bg-white/15 px-4 py-5 flex flex-col items-center gap-2">
            <span className="text-xs font-semibold uppercase tracking-widest text-white/85">Số vé của bạn</span>
            <TicketBadge ticketNumber={t.ticketNumber} size="xl" />
            <div className="mt-2 inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-full bg-white text-emerald-700 font-bold text-sm">
              <Store className="h-4 w-4" />
              <span>VUI LÒNG ĐẾN {t.counterName || 'QUẦY'}</span>
            </div>
          </div>
          <button
            type="button"
            disabled={actionLoading || t.isAcknowledged}
            onClick={handleAckArrival}
            className={`w-full min-h-[52px] px-6 py-3.5 rounded-xl font-display font-extrabold text-base tracking-wide shadow flex items-center justify-center gap-2 ${
              t.isAcknowledged ? 'bg-emerald-950 text-white' : 'bg-white text-emerald-700 hover:bg-emerald-50'
            }`}
          >
            <Footprints className="h-5 w-5" />
            <span>
              {t.isAcknowledged ? 'ĐÃ BÁO NHÂN VIÊN (VUI LÒNG LẠI QUẦY)' : 'TÔI ĐANG ĐẾN / ĐÃ TỚI'}
            </span>
          </button>
        </section>
      );
    }

    if (t.status === 'NO_SHOW') {
      const mm = String(Math.floor(remainingSeconds / 60)).padStart(2, '0');
      const ss = String(remainingSeconds % 60).padStart(2, '0');
      return (
        <section className="rounded-2xl bg-gradient-to-br from-amber-500 to-amber-600 text-white shadow-lg p-5 flex flex-col items-center text-center gap-4">
          <Hourglass className="h-10 w-10" />
          <div>
            <h1 className="text-xl font-display font-extrabold uppercase">Bạn đang bị đánh dấu vắng mặt</h1>
            <p className="text-xs text-amber-100 mt-1">
              Nếu bạn đã quay lại cửa hàng, vui lòng xuất trình màn hình này cho nhân viên tại quầy để phục hồi lượt
            </p>
          </div>
          <div className="w-full rounded-xl bg-white/15 py-3 px-4 flex flex-col items-center">
            <TicketBadge ticketNumber={t.ticketNumber} size="lg" />
            <span className="text-xs text-amber-50 mt-1">
              {t.displayName} • Nhóm {t.partySize} người
            </span>
          </div>
          <div className="w-full rounded-xl bg-white text-slate-900 p-4">
            <div className="text-xs font-bold uppercase text-amber-700">Thời gian ân hạn còn lại</div>
            <div className="font-mono font-black text-4xl text-amber-600 mt-1">
              {mm}:{ss}
            </div>
          </div>
        </section>
      );
    }

    if (t.status === 'COMPLETED') {
      return (
        <section className="rounded-2xl border border-emerald-200 dark:border-emerald-800 bg-white dark:bg-slate-900 p-6 text-center space-y-4">
          <div className="mx-auto flex h-16 w-16 items-center justify-center rounded-full bg-emerald-50 dark:bg-emerald-950/40 text-emerald-600">
            <CheckCircle2 className="h-8 w-8" />
          </div>
          <h1 className="text-xl font-display font-black uppercase">Lượt phục vụ đã hoàn tất</h1>
          <TicketBadge ticketNumber={t.ticketNumber} size="lg" />
          <p className="text-xs text-slate-500">Cảm ơn bạn đã sử dụng dịch vụ tại {t.branchName}!</p>
          <Link
            to="/"
            className="w-full h-11 rounded-xl bg-indigo-600 text-white font-semibold text-sm flex items-center justify-center gap-2"
          >
            <QrScannerIcon className="h-4 w-4" />
            <span>Quay lại trang chủ</span>
          </Link>
        </section>
      );
    }

    if (t.status === 'CANCELLED' || t.status === 'EXPIRED') {
      return (
        <section className="rounded-2xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-6 text-center space-y-4">
          <div className="mx-auto flex h-16 w-16 items-center justify-center rounded-full bg-rose-50 dark:bg-rose-950/40 text-rose-600">
            <XCircle className="h-8 w-8" />
          </div>
          <h1 className="text-xl font-display font-black uppercase">
            {t.status === 'EXPIRED' ? 'Phiên làm việc đã kết thúc' : 'Lượt vé đã bị hủy'}
          </h1>
          <div className="line-through text-slate-400">
            <TicketBadge ticketNumber={t.ticketNumber} size="lg" />
          </div>
          <Link
            to="/"
            className="w-full h-12 rounded-xl bg-indigo-600 text-white font-semibold text-sm flex items-center justify-center gap-2"
          >
            <QrScannerIcon className="h-4 w-4" />
            <span>QUÉT MÃ LẤY SỐ MỚI</span>
          </Link>
        </section>
      );
    }

    return (
      <>
        <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-5 shadow-xs flex flex-col items-center text-center">
          <div className="inline-flex items-center gap-1.5 rounded-full border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800 px-3 py-1 mb-3">
            <span className={`h-2 w-2 rounded-full ${connected ? 'bg-indigo-600 animate-pulse' : 'bg-amber-500'}`} />
            <span className="text-[11px] font-medium text-slate-500">
              {connected ? 'Trực tiếp • Cập nhật tự động' : 'Đang kết nối lại...'}
            </span>
          </div>
          <span className="text-xs font-medium uppercase tracking-wider text-slate-400">Số thứ tự của bạn</span>
          <div className="my-2 text-slate-900 dark:text-white">
            <TicketBadge ticketNumber={t.ticketNumber} size="xl" />
          </div>
          <div className="text-sm text-slate-600 dark:text-slate-300 mt-1 mb-3">
            Chào bạn, <strong>{t.displayName}</strong> • Nhóm {t.partySize} người
          </div>
          <div className="inline-flex items-center gap-1.5 rounded-full bg-amber-50 dark:bg-amber-950/40 border border-amber-200 dark:border-amber-800 px-3 py-1 text-xs font-semibold text-amber-800 dark:text-amber-300">
            <Hourglass className="h-3.5 w-3.5" />
            <span>{t.status === 'SERVING' ? `Đang phục vụ tại ${t.counterName || 'quầy'}` : 'Đang chờ phục vụ'}</span>
          </div>
        </section>

        <section className="grid grid-cols-2 gap-3">
          <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-4 text-center">
            <Users className="mx-auto h-5 w-5 text-indigo-600 mb-1.5" />
            <div className="text-xl font-bold font-display">{t.aheadCount} nhóm</div>
            <p className="text-[11px] text-slate-500 mt-0.5">Đang chờ phía trước bạn</p>
          </div>
          <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-4 text-center">
            <Clock className="mx-auto h-5 w-5 text-indigo-600 mb-1.5" />
            <div className="text-xl font-bold font-display">
              {t.estimatedWaitMinutes === null ? 'Tạm ngưng' : `~${t.estimatedWaitMinutes} phút`}
            </div>
            <p className="text-[11px] text-slate-500 mt-0.5">Thời gian chờ ước tính</p>
          </div>
        </section>

        <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-4">
          <div className="flex items-center justify-between mb-4">
            <span className="text-xs font-semibold uppercase tracking-wider text-slate-400">Tiến trình lượt chờ</span>
            <span className="text-xs font-medium text-indigo-600 bg-indigo-50 dark:bg-indigo-950 px-2 py-0.5 rounded-full">
              {t.status === 'SERVING' ? 'Bước 4 / 4' : 'Bước 2 / 4'}
            </span>
          </div>
          <div className="grid grid-cols-4 gap-2 text-center">
            {[
              { label: 'Đã lấy số', done: true },
              { label: 'Đang chờ', active: t.status === 'WAITING', done: t.status === 'SERVING' },
              { label: 'Tới lượt', done: t.status === 'SERVING' },
              { label: 'Phục vụ', active: t.status === 'SERVING' },
            ].map((step, idx) => (
              <div key={step.label} className="flex flex-col items-center">
                <div
                  className={`flex h-7 w-7 items-center justify-center rounded-full text-xs font-bold ${
                    step.done || step.active
                      ? 'bg-indigo-600 text-white'
                      : 'bg-slate-100 dark:bg-slate-800 text-slate-400'
                  }`}
                >
                  {step.done ? <Check className="h-3.5 w-3.5" /> : idx + 1}
                </div>
                <span className="mt-1.5 text-[11px] font-medium">{step.label}</span>
              </div>
            ))}
          </div>
        </section>

        <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-3.5 flex items-start gap-2.5">
          <Info className="h-4 w-4 text-indigo-600 shrink-0 mt-0.5" />
          <p className="text-xs text-slate-500 leading-relaxed">
            Trang web sẽ tự động cập nhật trạng thái thời gian thực khi nhân viên gọi số của bạn.
          </p>
        </div>

        {t.status === 'WAITING' && (
          <button
            type="button"
            onClick={() => setShowCancelModal(true)}
            className="w-full py-2.5 px-4 rounded-xl border border-rose-200 dark:border-rose-900 text-rose-600 text-xs font-medium flex items-center justify-center gap-1.5 hover:bg-rose-50 dark:hover:bg-rose-950/30"
          >
            <XCircle className="h-4 w-4" />
            <span>Hủy lượt chờ này</span>
          </button>
        )}
      </>
    );
  };

  return (
    <div className="min-h-screen bg-[#F9FAFB] dark:bg-[#0F172A] text-slate-900 dark:text-slate-100 px-4 py-5">
      <div className="mx-auto max-w-md space-y-4">
        <header className="flex items-center justify-between">
          <div className="inline-flex items-center gap-2 rounded-full border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 px-3 py-1">
            <QrCode className="h-4 w-4 text-indigo-600" />
            <span className="text-xs font-semibold">
              {ticket ? `${ticket.branchName} • ${ticket.queueName}` : 'QR-Wait • Theo dõi vé'}
            </span>
          </div>
          <ThemeToggle />
        </header>

        {loading ? (
          <div className="py-12 text-center text-sm text-slate-500">Đang tải thông tin vé...</div>
        ) : errorMsg ? (
          <div className="rounded-2xl border border-rose-200 bg-rose-50 p-6 text-center text-xs text-rose-700">
            {errorMsg}
          </div>
        ) : ticket ? (
          renderBody(ticket)
        ) : null}

        {showCancelModal && (
          <div className="fixed inset-0 z-50 bg-slate-900/40 backdrop-blur-xs flex items-center justify-center p-4">
            <div className="w-full max-w-xs rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 p-5 text-center space-y-4 shadow-xl">
              <AlertTriangle className="mx-auto h-8 w-8 text-rose-600" />
              <h2 className="text-base font-bold">Xác nhận hủy vé?</h2>
              <p className="text-xs text-slate-500">
                Bạn sẽ mất số thứ tự hiện tại và cần quét lại mã QR nếu muốn xếp hàng lại.
              </p>
              <div className="grid grid-cols-2 gap-2">
                <button
                  type="button"
                  onClick={() => setShowCancelModal(false)}
                  className="py-2 rounded-lg border border-slate-200 dark:border-slate-700 text-xs font-semibold"
                >
                  Giữ vé lại
                </button>
                <button
                  type="button"
                  disabled={actionLoading}
                  onClick={handleConfirmCancel}
                  className="py-2 rounded-lg bg-rose-600 text-white text-xs font-semibold disabled:opacity-50"
                >
                  Đồng ý hủy
                </button>
              </div>
            </div>
          </div>
        )}

        <footer className="pt-2 text-center text-[11px] text-slate-400 flex items-center justify-center gap-1">
          <ShieldCheck className="h-3.5 w-3.5" />
          <span>Hệ thống xếp hàng tự động QR-Wait</span>
        </footer>
      </div>
    </div>
  );
}
