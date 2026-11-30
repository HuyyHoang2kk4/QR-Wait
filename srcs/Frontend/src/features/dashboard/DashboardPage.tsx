import React, { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Ticket,
  Hourglass,
  CheckCircle2,
  TrendingUp,
  Download,
  PlusCircle,
  BarChart3,
  ListOrdered,
  Store,
  X,
} from 'lucide-react';
import {
  ResponsiveContainer,
  BarChart,
  Bar,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
} from 'recharts';
import { DashboardLayout } from '../../components/layout/DashboardLayout';
import { TicketBadge } from '../../components/ui/TicketBadge';
import { useWebSocket } from '../../app/WebSocketProvider';
import { axiosClient, extractApiError } from '../../lib/axiosClient';
import { useBranchSelection } from '../../lib/useBranchSelection';
import { ApiResponse, CounterDto, QueueDto, QueueStatus, StaffQueueStateDto } from '../../lib/types';

export interface DashboardQueueRow {
  id: string;
  name: string;
  prefix: string;
  waitingCount: number;
  estimatedWaitMinutes: number;
  currentServingTicket: string | null;
  status: QueueStatus;
}

export interface DashboardHourlyPoint {
  hourLabel: string;
  issuedCount: number;
  completedCount: number;
}

/**
 * SCR-03: Executive Dashboard (Ket noi M2 + M3 + live WebSocket)
 */
export function DashboardPage() {
  const { branches, selectedBranchId, setSelectedBranchId, reloadBranches, loadingBranches } =
    useBranchSelection();
  const { subscribe } = useWebSocket();

  const [queues, setQueues] = useState<DashboardQueueRow[]>([]);
  const [activeCounters, setActiveCounters] = useState(0);
  const [hourlyTraffic] = useState<DashboardHourlyPoint[]>([]);
  const [branchModalOpen, setBranchModalOpen] = useState(false);
  const [branchName, setBranchName] = useState('');
  const [branchAddress, setBranchAddress] = useState('');
  const [branchLat, setBranchLat] = useState('10.7745');
  const [branchLng, setBranchLng] = useState('106.7035');
  const [branchError, setBranchError] = useState<string | null>(null);
  const [savingBranch, setSavingBranch] = useState(false);

  const loadDashboardData = useCallback(async () => {
    if (!selectedBranchId) {
      setQueues([]);
      setActiveCounters(0);
      return;
    }
    const [qRes, cRes] = await Promise.all([
      axiosClient.get<ApiResponse<QueueDto[]>>(`/branches/${selectedBranchId}/queues`),
      axiosClient.get<ApiResponse<CounterDto[]>>(`/branches/${selectedBranchId}/counters`),
    ]);

    const rawQueues = qRes.data.data;
    const rawCounters = cRes.data.data;
    setActiveCounters(rawCounters.filter((c) => c.isActive).length);

    const states = await Promise.all(
      rawQueues.map((q) =>
        axiosClient
          .get<ApiResponse<StaffQueueStateDto>>(`/staff/queues/${q.id}/state`)
          .then((r) => r.data.data)
          .catch(() => null),
      ),
    );

    setQueues(
      rawQueues.map((q, idx) => {
        const st = states[idx];
        const waitingCount = st ? st.waitingList.length : 0;
        return {
          id: q.id,
          name: q.name,
          prefix: q.prefix,
          waitingCount,
          estimatedWaitMinutes: waitingCount * q.avgServiceMinutes,
          currentServingTicket: st?.currentCounterTicket?.ticketNumber ?? null,
          status: q.status,
        };
      }),
    );
  }, [selectedBranchId]);

  useEffect(() => {
    loadDashboardData().catch(() => undefined);
  }, [loadDashboardData]);

  useEffect(() => {
    if (!selectedBranchId) return;
    return subscribe(`/topic/staff/${selectedBranchId}`, () => {
      loadDashboardData().catch(() => undefined);
    });
  }, [selectedBranchId, subscribe, loadDashboardData]);

  const handleCreateBranch = async (e: React.FormEvent) => {
    e.preventDefault();
    setBranchError(null);
    setSavingBranch(true);
    try {
      const res = await axiosClient.post<ApiResponse<{ id: string }>>('/branches', {
        name: branchName.trim(),
        address: branchAddress.trim(),
        latitude: Number(branchLat),
        longitude: Number(branchLng),
      });
      await reloadBranches();
      setSelectedBranchId(res.data.data.id);
      setBranchModalOpen(false);
      setBranchName('');
      setBranchAddress('');
    } catch (err) {
      setBranchError(extractApiError(err).message);
    } finally {
      setSavingBranch(false);
    }
  };

  const totalWaiting = queues.reduce((acc, q) => acc + q.waitingCount, 0);

  return (
    <DashboardLayout
      branches={branches}
      selectedBranchId={selectedBranchId}
      onBranchChange={setSelectedBranchId}
    >
      <div className="flex flex-col gap-6">
        <section className="flex flex-col lg:flex-row lg:items-center justify-between gap-4">
          <div>
            <div className="inline-flex items-center gap-2 rounded-full border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 px-3 py-1 text-xs font-medium text-slate-600 dark:text-slate-300 mb-2">
              <span className="h-2 w-2 rounded-full bg-emerald-500 animate-pulse" />
              <span>Hệ thống quản trị thời gian thực</span>
            </div>
            <h1 className="font-display text-2xl lg:text-3xl font-bold tracking-tight">
              Tổng quan điều hành
            </h1>
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <button
              type="button"
              onClick={() => setBranchModalOpen(true)}
              className="inline-flex items-center gap-2 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 px-4 py-2.5 text-sm font-medium hover:bg-slate-50 dark:hover:bg-slate-800 transition-colors"
            >
              <Store className="h-4 w-4 text-indigo-600" />
              <span>+ Tạo chi nhánh</span>
            </button>
            <Link
              to="/analytics"
              className="inline-flex items-center gap-2 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 px-4 py-2.5 text-sm font-medium hover:bg-slate-50 dark:hover:bg-slate-800 transition-colors"
            >
              <Download className="h-4 w-4 text-slate-500" />
              <span>Tải báo cáo (CSV)</span>
            </Link>
            <Link
              to="/queues"
              className="inline-flex items-center gap-2 rounded-xl bg-indigo-600 px-4 py-2.5 text-sm font-semibold text-white shadow-sm hover:bg-indigo-700 transition-colors"
            >
              <PlusCircle className="h-4 w-4" />
              <span>Tạo hàng chờ mới</span>
            </Link>
          </div>
        </section>

        {!loadingBranches && branches.length === 0 && (
          <div className="rounded-2xl border border-indigo-200 dark:border-indigo-800 bg-indigo-50/70 dark:bg-indigo-950/40 p-5 flex flex-col sm:flex-row sm:items-center justify-between gap-4">
            <div>
              <h2 className="font-display font-bold text-base text-indigo-950 dark:text-indigo-100">
                Bước đầu tiên: Tạo chi nhánh cửa hàng của bạn
              </h2>
              <p className="text-xs text-indigo-700 dark:text-indigo-300 mt-1">
                Tổ chức mới chưa có chi nhánh nào. Tạo chi nhánh để bắt đầu lập hàng chờ, quầy phục vụ và mã QR lấy số.
              </p>
            </div>
            <button
              type="button"
              onClick={() => setBranchModalOpen(true)}
              className="shrink-0 rounded-xl bg-indigo-600 px-5 py-2.5 text-xs font-semibold text-white hover:bg-indigo-700"
            >
              Tạo chi nhánh đầu tiên
            </button>
          </div>
        )}

        <section className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-5">
          <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-5 shadow-xs">
            <div className="flex items-center justify-between mb-3">
              <span className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                Số hàng chờ mở
              </span>
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-indigo-50 dark:bg-indigo-950 text-indigo-600">
                <Ticket className="h-5 w-5" />
              </div>
            </div>
            <div className="font-display text-3xl font-extrabold">
              {queues.filter((q) => q.status === 'OPEN').length} / {queues.length}
            </div>
            <div className="mt-2 flex items-center gap-1.5 text-xs text-slate-500">
              <TrendingUp className="h-4 w-4 text-emerald-600" />
              <span>Hàng chờ đang nhận khách</span>
            </div>
          </div>

          <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-5 shadow-xs">
            <div className="flex items-center justify-between mb-3">
              <span className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                Đang chờ
              </span>
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-amber-50 dark:bg-amber-950/50 text-amber-600">
                <Hourglass className="h-5 w-5" />
              </div>
            </div>
            <div className="font-display text-3xl font-extrabold">
              {totalWaiting} <span className="text-base font-normal text-slate-500">nhóm</span>
            </div>
            <div className="mt-2 text-xs text-slate-500">Cập nhật qua WebSocket</div>
          </div>

          <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-5 shadow-xs">
            <div className="flex items-center justify-between mb-3">
              <span className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                Quầy đang hoạt động
              </span>
              <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-emerald-50 dark:bg-emerald-950/50 text-emerald-600">
                <CheckCircle2 className="h-5 w-5" />
              </div>
            </div>
            <div className="font-display text-3xl font-extrabold">
              {activeCounters} <span className="text-base font-normal text-slate-500">quầy</span>
            </div>
            <div className="mt-2 text-xs text-slate-500">Theo chi nhánh đang chọn</div>
          </div>

          <div className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-5 shadow-xs">
            <div className="flex items-center justify-between mb-3">
              <span className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                Chi nhánh quản lý
              </span>
              <span className="text-xs text-slate-400">{branches.length} điểm</span>
            </div>
            <div className="font-display text-3xl font-extrabold mb-2">{branches.length}</div>
            <div className="text-xs text-slate-500">Đã đồng bộ từ PostgreSQL</div>
          </div>
        </section>

        <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-6 shadow-xs">
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 mb-5">
            <div>
              <h2 className="font-display text-lg font-bold">Mật độ lưu lượng khách theo khung giờ hôm nay</h2>
              <p className="text-xs text-slate-500 mt-0.5">
                Phân hệ Analytics M10 sẽ tổng hợp biểu đồ theo khung giờ từ dữ liệu vé
              </p>
            </div>
          </div>

          {hourlyTraffic.length > 0 ? (
            <div className="h-64 w-full">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={hourlyTraffic}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#E2E8F0" />
                  <XAxis dataKey="hourLabel" tick={{ fontSize: 12 }} />
                  <YAxis tick={{ fontSize: 12 }} />
                  <Tooltip />
                  <Bar dataKey="issuedCount" name="Lượt lấy vé" fill="#4F46E5" radius={[4, 4, 0, 0]} />
                  <Bar dataKey="completedCount" name="Hoàn tất" fill="#10B981" radius={[4, 4, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>
          ) : (
            <div className="flex flex-col items-center justify-center py-10 text-center text-slate-400 border border-dashed border-slate-200 dark:border-slate-800 rounded-xl">
              <BarChart3 className="h-8 w-8 mb-2 opacity-50" />
              <p className="text-xs">Thống kê biểu đồ chi tiết thuộc phân hệ M10 (Analytics).</p>
            </div>
          )}
        </section>

        <section className="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 shadow-xs overflow-hidden">
          <div className="px-6 py-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between">
            <h2 className="font-display text-base font-bold">Trạng thái các Hàng chờ trực tiếp</h2>
            <span className="text-xs text-slate-500">{queues.length} hàng chờ</span>
          </div>

          {queues.length > 0 ? (
            <div className="overflow-x-auto">
              <table className="w-full text-left border-collapse">
                <thead>
                  <tr className="bg-slate-50 dark:bg-slate-800/60 text-slate-500 text-[11px] font-semibold uppercase tracking-wider">
                    <th className="py-3 px-6">Tên Hàng Chờ</th>
                    <th className="py-3 px-4">Tiền Tố</th>
                    <th className="py-3 px-4">Đang Chờ</th>
                    <th className="py-3 px-4">Đang Phục Vụ</th>
                    <th className="py-3 px-4 text-center">Trạng Thái</th>
                    <th className="py-3 px-6 text-right">Thao Tác</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-slate-100 dark:divide-slate-800 text-sm">
                  {queues.map((q) => (
                    <tr key={q.id}>
                      <td className="py-3.5 px-6 font-semibold">{q.name}</td>
                      <td className="py-3.5 px-4 font-mono font-bold text-indigo-600">[{q.prefix}]</td>
                      <td className="py-3.5 px-4">{q.waitingCount} nhóm</td>
                      <td className="py-3.5 px-4">
                        {q.currentServingTicket ? <TicketBadge ticketNumber={q.currentServingTicket} size="sm" /> : '--'}
                      </td>
                      <td className="py-3.5 px-4 text-center text-xs font-semibold">{q.status}</td>
                      <td className="py-3.5 px-6 text-right">
                        <Link to="/staff/panel" className="text-xs font-semibold text-indigo-600 hover:underline">
                          Mở Staff Panel
                        </Link>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <div className="flex flex-col items-center justify-center py-12 text-center text-slate-400">
              <ListOrdered className="h-9 w-9 mb-2 opacity-50" />
              <p className="text-sm font-semibold text-slate-600 dark:text-slate-300">Chưa có hàng chờ nào</p>
              <p className="text-xs mt-1">
                Hãy tạo hàng chờ &amp; quầy đầu tiên ở mục{' '}
                <Link to="/queues" className="text-indigo-600 font-semibold hover:underline">
                  Quản lý Hàng chờ
                </Link>
                .
              </p>
            </div>
          )}
        </section>
      </div>

      {branchModalOpen && (
        <div className="fixed inset-0 z-50 bg-slate-900/40 flex items-center justify-center p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-6 shadow-xl">
            <div className="flex items-center justify-between mb-4">
              <h3 className="font-display font-bold text-base">Tạo chi nhánh mới</h3>
              <button type="button" onClick={() => setBranchModalOpen(false)} className="text-slate-400">
                <X className="h-4 w-4" />
              </button>
            </div>
            {branchError && (
              <div className="mb-3 rounded-lg bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-800 px-3 py-2 text-xs text-rose-700 dark:text-rose-300">
                {branchError}
              </div>
            )}
            <form onSubmit={handleCreateBranch} className="space-y-3.5">
              <div>
                <label className="block text-xs font-semibold mb-1">Tên chi nhánh *</label>
                <input
                  type="text"
                  required
                  value={branchName}
                  onChange={(e) => setBranchName(e.target.value)}
                  placeholder="VD: Chi nhánh Nguyễn Huệ..."
                  className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">Địa chỉ *</label>
                <input
                  type="text"
                  required
                  value={branchAddress}
                  onChange={(e) => setBranchAddress(e.target.value)}
                  placeholder="42 Nguyễn Huệ, Quận 1"
                  className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-sm"
                />
              </div>
              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-xs font-semibold mb-1">Vĩ độ (Latitude)</label>
                  <input
                    type="number"
                    step="any"
                    required
                    value={branchLat}
                    onChange={(e) => setBranchLat(e.target.value)}
                    className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-sm"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Kinh độ (Longitude)</label>
                  <input
                    type="number"
                    step="any"
                    required
                    value={branchLng}
                    onChange={(e) => setBranchLng(e.target.value)}
                    className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-sm"
                  />
                </div>
              </div>
              <div className="pt-2 flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setBranchModalOpen(false)}
                  className="px-4 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-xs font-semibold"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={savingBranch}
                  className="px-5 py-2 rounded-xl bg-indigo-600 text-white text-xs font-semibold hover:bg-indigo-700 disabled:opacity-60"
                >
                  {savingBranch ? 'Đang tạo...' : 'Lưu chi nhánh'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </DashboardLayout>
  );
}
