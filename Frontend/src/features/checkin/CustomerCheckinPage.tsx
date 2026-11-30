import React, { useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { QrCode, Hourglass, User, ArrowRight, ShieldCheck, AlertTriangle } from 'lucide-react';
import { ThemeToggle } from '../../components/ui/ThemeToggle';
import { axiosClient, extractApiError } from '../../lib/axiosClient';
import { getOrCreateDeviceToken } from '../../lib/deviceToken';
import { ApiResponse, CheckinContextDto, TicketDetailDto } from '../../lib/types';

function requestBrowserCoordinates(): Promise<{ latitude: number; longitude: number }> {
  return new Promise((resolve, reject) => {
    if (!navigator.geolocation) {
      reject(new Error('Trình duyệt không hỗ trợ định vị GPS.'));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (pos) =>
        resolve({
          latitude: pos.coords.latitude,
          longitude: pos.coords.longitude,
        }),
      () => reject(new Error('Vui lòng cho phép chia sẻ vị trí GPS để lấy số tại cửa hàng này.')),
      { enableHighAccuracy: true, timeout: 10000 },
    );
  });
}

/**
 * SCR-06: Man hinh Khach hang quet QR lay so tu phuc vu (FR-014..019)
 */
export function CustomerCheckinPage() {
  const { qrToken } = useParams<{ qrToken: string }>();
  const navigate = useNavigate();

  const [context, setContext] = useState<CheckinContextDto | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [customerName, setCustomerName] = useState('');
  const [partySize, setPartySize] = useState<number>(1);
  const [notes, setNotes] = useState('');
  const [feedback, setFeedback] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (!qrToken) {
      setLoadError('Mã QR không hợp lệ.');
      setLoading(false);
      return;
    }
    const deviceToken = getOrCreateDeviceToken();
    setLoading(true);
    setLoadError(null);

    axiosClient
      .get<ApiResponse<CheckinContextDto>>(`/public/checkin/${qrToken}`, {
        headers: { 'X-Device-Token': deviceToken },
      })
      .then((res) => {
        const ctx = res.data.data;
        if (ctx.activeTicketId) {
          navigate(`/ticket/${ctx.activeTicketId}`, { replace: true });
          return;
        }
        setContext(ctx);
        setPartySize(ctx.minPartySize);
      })
      .catch((err) => {
        setLoadError(extractApiError(err).message);
      })
      .finally(() => setLoading(false));
  }, [qrToken, navigate]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!qrToken || !context) return;
    const trimmedName = customerName.trim();
    if (trimmedName.length < 2) {
      setFeedback('Vui lòng nhập tên của bạn (tối thiểu 2 ký tự) để nhân viên gọi số.');
      return;
    }

    setFeedback(null);
    setSubmitting(true);
    try {
      let coords: { latitude?: number; longitude?: number } = {};
      if (context.isGeoEnabled) {
        coords = await requestBrowserCoordinates();
      }

      const deviceToken = getOrCreateDeviceToken();
      const res = await axiosClient.post<ApiResponse<TicketDetailDto>>('/public/tickets', {
        qrToken,
        displayName: trimmedName,
        notes: notes.trim() || null,
        partySize,
        deviceToken,
        ...coords,
      });

      navigate(`/ticket/${res.data.data.id}`, { replace: true });
    } catch (err) {
      const apiErr = extractApiError(err);
      if (apiErr.errorCode === 'ERR_ACTIVE_TICKET_EXISTS' && apiErr.details?.activeTicketId) {
        navigate(`/ticket/${String(apiErr.details.activeTicketId)}`, { replace: true });
        return;
      }
      setFeedback(err instanceof Error && !('response' in err) ? err.message : apiErr.message);
    } finally {
      setSubmitting(false);
    }
  };

  const partyOptions: number[] = [];
  if (context) {
    const start = context.minPartySize;
    const end = Math.min(context.maxPartySize, start + 4);
    for (let i = start; i <= end; i++) {
      partyOptions.push(i);
    }
  }

  return (
    <div className="min-h-screen bg-white dark:bg-[#0F172A] text-gray-900 dark:text-slate-100 flex flex-col">
      <main className="flex-1 flex flex-col w-full max-w-md mx-auto px-5 py-6 justify-between">
        <div>
          <header className="flex items-center justify-between pb-4 border-b border-gray-100 dark:border-slate-800">
            <div className="flex items-center gap-2.5 min-w-0">
              <div className="w-9 h-9 rounded-lg bg-indigo-600 flex items-center justify-center text-white shadow-sm shrink-0">
                <QrCode className="h-5 w-5" />
              </div>
              <div className="flex items-center gap-2 min-w-0">
                <span className="text-sm font-semibold tracking-tight font-display truncate">
                  {context?.organizationName || 'QR-Wait'}
                </span>
                <span className="text-[11px] font-medium bg-gray-100 dark:bg-slate-800 text-gray-600 dark:text-slate-300 px-2 py-0.5 rounded-full truncate">
                  {context?.branchName || `QR: ${qrToken || '--'}`}
                </span>
              </div>
            </div>
            <ThemeToggle />
          </header>

          {loading ? (
            <div className="py-16 text-center text-sm text-slate-500">Đang tải thông tin hàng chờ...</div>
          ) : loadError ? (
            <div className="mt-8 rounded-2xl border border-rose-200 dark:border-rose-800 bg-rose-50 dark:bg-rose-950/40 p-6 text-center space-y-3">
              <AlertTriangle className="mx-auto h-9 w-9 text-rose-600" />
              <h1 className="font-display font-bold text-base text-rose-800 dark:text-rose-200">
                Không thể mở Check-in
              </h1>
              <p className="text-xs text-rose-700 dark:text-rose-300">{loadError}</p>
            </div>
          ) : (
            context && (
              <>
                <div className="flex flex-col items-center mt-5 mb-6 text-center">
                  <p className="text-xs font-semibold tracking-wider text-gray-500 dark:text-slate-400 uppercase">
                    {context.queueName} ([{context.queuePrefix}])
                  </p>
                  <div className="mt-2.5 inline-flex items-center gap-1.5 px-3 py-1.5 rounded-full bg-amber-50 dark:bg-amber-950/40 border border-amber-200/70 dark:border-amber-800 text-amber-800 dark:text-amber-300 text-[13px] font-medium">
                    <Hourglass className="h-3.5 w-3.5 text-amber-600" />
                    <span>
                      {context.queueStatus !== 'OPEN'
                        ? `Hàng chờ đang ${context.queueStatus}`
                        : context.estimatedWaitMinutes === null
                          ? `${context.waitingCount} nhóm đang chờ • Đang tạm ngưng gọi số`
                          : `${context.waitingCount} nhóm đang chờ • ~${context.estimatedWaitMinutes} phút`}
                    </span>
                  </div>
                </div>

                {feedback && (
                  <div className="mb-4 rounded-lg border border-rose-200 dark:border-rose-800 bg-rose-50 dark:bg-rose-950/40 px-3.5 py-2.5 text-xs font-medium text-rose-700 dark:text-rose-300">
                    {feedback}
                  </div>
                )}

                <form onSubmit={handleSubmit} className="space-y-4">
                  <div>
                    <label htmlFor="customerName" className="block text-xs font-medium text-gray-700 dark:text-slate-300 mb-1.5">
                      Tên của bạn <span className="text-red-500">*</span>
                    </label>
                    <div className="relative">
                      <div className="absolute inset-y-0 left-0 pl-3 flex items-center pointer-events-none text-gray-400">
                        <User className="h-4 w-4" />
                      </div>
                      <input
                        id="customerName"
                        type="text"
                        required
                        minLength={2}
                        maxLength={30}
                        autoComplete="off"
                        value={customerName}
                        onChange={(e) => setCustomerName(e.target.value)}
                        placeholder="Nhập tên để nhân viên gọi số..."
                        className="w-full h-11 pl-9 pr-3.5 bg-white dark:bg-slate-900 border border-gray-200 dark:border-slate-700 rounded-lg text-sm placeholder-gray-400 focus:outline-none focus:border-indigo-600 focus:ring-1 focus:ring-indigo-600 transition-colors"
                      />
                    </div>
                  </div>

                  <div>
                    <div className="flex items-center justify-between mb-1.5">
                      <label className="text-xs font-medium text-gray-700 dark:text-slate-300">
                        Số lượng người <span className="text-red-500">*</span>
                      </label>
                      <span className="text-xs font-medium text-indigo-600 dark:text-indigo-400">
                        {partySize} người (tối đa {context.maxPartySize})
                      </span>
                    </div>
                    <div className="grid grid-cols-5 gap-2">
                      {partyOptions.map((size) => {
                        const selected = partySize === size;
                        return (
                          <button
                            key={size}
                            type="button"
                            onClick={() => setPartySize(size)}
                            className={`h-10 rounded-lg text-sm flex items-center justify-center transition-all ${
                              selected
                                ? 'font-semibold bg-indigo-600 text-white border border-indigo-600 shadow-xs'
                                : 'font-medium bg-gray-50 dark:bg-slate-800 hover:bg-gray-100 dark:hover:bg-slate-700 border border-gray-200 dark:border-slate-700 text-gray-700 dark:text-slate-200'
                            }`}
                          >
                            {size}
                          </button>
                        );
                      })}
                    </div>
                    {context.maxPartySize > context.minPartySize + 4 && (
                      <input
                        type="number"
                        min={context.minPartySize}
                        max={context.maxPartySize}
                        value={partySize}
                        onChange={(e) => setPartySize(Number(e.target.value))}
                        className="mt-2 w-full h-9 px-3 rounded-lg border border-gray-200 dark:border-slate-700 bg-white dark:bg-slate-900 text-xs"
                      />
                    )}
                  </div>

                  <div>
                    <label htmlFor="customerNote" className="block text-xs font-medium text-gray-700 dark:text-slate-300 mb-1.5">
                      Ghi chú <span className="text-xs text-gray-400 font-normal">(Không bắt buộc)</span>
                    </label>
                    <textarea
                      id="customerNote"
                      rows={2}
                      maxLength={255}
                      value={notes}
                      onChange={(e) => setNotes(e.target.value)}
                      placeholder="Yêu cầu thêm nếu có..."
                      className="w-full p-3 bg-white dark:bg-slate-900 border border-gray-200 dark:border-slate-700 rounded-lg text-sm placeholder-gray-400 focus:outline-none focus:border-indigo-600 focus:ring-1 focus:ring-indigo-600 transition-colors resize-none"
                    />
                  </div>

                  <div className="pt-2">
                    <button
                      type="submit"
                      disabled={submitting || context.queueStatus !== 'OPEN'}
                      className="w-full h-11 bg-indigo-600 hover:bg-indigo-700 text-white rounded-lg font-display font-semibold text-sm tracking-wide flex items-center justify-center gap-2 shadow-sm disabled:opacity-50 transition-all"
                    >
                      <span>{submitting ? 'ĐANG CẤP SỐ...' : 'LẤY SỐ NGAY'}</span>
                      <ArrowRight className="h-4 w-4" />
                    </button>
                  </div>
                </form>
              </>
            )
          )}
        </div>

        <footer className="mt-8 pt-4 pb-2 flex items-center justify-center gap-1.5 text-center text-xs text-gray-400 border-t border-gray-100 dark:border-slate-800">
          <ShieldCheck className="h-4 w-4 shrink-0" />
          <span>Không cần cài app • Tuyệt đối không lưu số điện thoại hay thông tin cá nhân</span>
        </footer>
      </main>
    </div>
  );
}
