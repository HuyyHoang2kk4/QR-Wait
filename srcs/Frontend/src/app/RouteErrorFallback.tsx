import { useRouteError } from 'react-router-dom';

export function RouteErrorFallback() {
  const err = useRouteError() as Error | null;
  return (
    <div className="min-h-screen flex items-center justify-center bg-[#F9FAFB] dark:bg-[#0F172A] px-4 text-slate-900 dark:text-slate-100">
      <div className="max-w-md w-full rounded-2xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-6 text-center space-y-4 shadow-sm">
        <h1 className="font-display font-bold text-lg text-rose-600">Có lỗi hiển thị trang</h1>
        <p className="text-xs text-slate-500 break-words">
          {err?.message || 'Trạng thái phiên trình duyệt cần tải lại.'}
        </p>
        <div className="flex justify-center gap-2">
          <button
            type="button"
            onClick={() => window.location.reload()}
            className="px-4 py-2 rounded-xl bg-indigo-600 text-white text-xs font-semibold hover:bg-indigo-700"
          >
            Tải lại trang
          </button>
          <a
            href="/login"
            className="px-4 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-xs font-semibold"
          >
            Về đăng nhập
          </a>
        </div>
      </div>
    </div>
  );
}
