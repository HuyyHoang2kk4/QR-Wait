import React, { useCallback, useEffect, useState } from 'react';
import {
  Users,
  Tv,
  UserPlus,
  Search,
  Copy,
  Mic,
  Upload,
  X,
  BellRing,
} from 'lucide-react';
import { DashboardLayout } from '../../components/layout/DashboardLayout';
import { useBranchSelection } from '../../lib/useBranchSelection';
import { axiosClient, extractApiError } from '../../lib/axiosClient';
import { ApiResponse, OrganizationDto, UserRole, UserSummary } from '../../lib/types';

type SettingsTab = 'team' | 'display';

/**
 * SCR-11: Cai dat He thong, Thanh vien & Man hinh TV / Am thanh TTS (FR-003..005, FR-036)
 */
export function SettingsPage() {
  const { branches, selectedBranch, selectedBranchId, setSelectedBranchId, reloadBranches } =
    useBranchSelection();

  const [activeTab, setActiveTab] = useState<SettingsTab>('team');
  const [members, setMembers] = useState<UserSummary[]>([]);
  const [org, setOrg] = useState<OrganizationDto | null>(null);
  const [orgNameInput, setOrgNameInput] = useState('');
  const [orgTimezoneInput, setOrgTimezoneInput] = useState('Asia/Ho_Chi_Minh');
  const [searchTerm, setSearchTerm] = useState('');
  const [ttsEnabled, setTtsEnabled] = useState(true);
  const [addModalOpen, setAddModalOpen] = useState(false);
  const [feedback, setFeedback] = useState<string | null>(null);

  const [newName, setNewName] = useState('');
  const [newEmail, setNewEmail] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [newRole, setNewRole] = useState<UserRole>('STAFF');
  const [newBranchIds, setNewBranchIds] = useState<string[]>([]);

  const loadSettingsData = useCallback(async () => {
    const [usersRes, orgRes] = await Promise.all([
      axiosClient.get<ApiResponse<UserSummary[]>>('/users'),
      axiosClient.get<ApiResponse<OrganizationDto>>('/organization'),
    ]);
    setMembers(usersRes.data.data);
    setOrg(orgRes.data.data);
    setOrgNameInput(orgRes.data.data.name);
    setOrgTimezoneInput(orgRes.data.data.timezone);
  }, []);

  useEffect(() => {
    loadSettingsData().catch(() => undefined);
  }, [loadSettingsData]);

  useEffect(() => {
    if (selectedBranch) {
      setTtsEnabled(selectedBranch.ttsEnabled);
    }
  }, [selectedBranch]);

  const filteredMembers = members.filter(
    (m) =>
      m.displayName.toLowerCase().includes(searchTerm.toLowerCase()) ||
      m.email.toLowerCase().includes(searchTerm.toLowerCase()),
  );

  const openAddModal = () => {
    setFeedback(null);
    setNewBranchIds(selectedBranchId ? [selectedBranchId] : branches.map((b) => b.id));
    setAddModalOpen(true);
  };

  const handleCreateMember = async (e: React.FormEvent) => {
    e.preventDefault();
    setFeedback(null);
    try {
      await axiosClient.post('/users', {
        displayName: newName.trim(),
        email: newEmail.trim(),
        password: newPassword,
        role: newRole,
        branchIds: newBranchIds,
      });
      setAddModalOpen(false);
      setNewName('');
      setNewEmail('');
      setNewPassword('');
      setFeedback('Đã tạo tài khoản nhân sự thành công.');
      await loadSettingsData();
    } catch (err) {
      setFeedback(extractApiError(err).message);
    }
  };

  const handleToggleUserStatus = async (member: UserSummary) => {
    setFeedback(null);
    try {
      await axiosClient.patch(`/users/${member.id}/status`, { isActive: !member.isActive });
      await loadSettingsData();
    } catch (err) {
      setFeedback(extractApiError(err).message);
    }
  };

  const handleToggleTts = async (enabled: boolean) => {
    if (!selectedBranchId) return;
    setTtsEnabled(enabled);
    try {
      await axiosClient.patch(`/branches/${selectedBranchId}/tts`, { ttsEnabled: enabled });
      await reloadBranches();
      setFeedback('Đã cập nhật cấu hình giọng đọc TTS cho chi nhánh.');
    } catch (err) {
      setFeedback(extractApiError(err).message);
    }
  };

  const handleSaveOrg = async (e: React.FormEvent) => {
    e.preventDefault();
    setFeedback(null);
    try {
      await axiosClient.put('/organization', {
        name: orgNameInput.trim(),
        timezone: orgTimezoneInput.trim(),
      });
      setFeedback('Đã cập nhật hồ sơ doanh nghiệp.');
      await loadSettingsData();
    } catch (err) {
      setFeedback(extractApiError(err).message);
    }
  };

  const handleLogoUpload = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setFeedback(null);
    const formData = new FormData();
    formData.append('file', file);
    try {
      await axiosClient.post('/organization/logo', formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
      });
      setFeedback('Đã tải lên Logo tổ chức thành công.');
      await loadSettingsData();
    } catch (err) {
      setFeedback(extractApiError(err).message);
    }
  };

  return (
    <DashboardLayout
      branches={branches}
      selectedBranchId={selectedBranchId}
      onBranchChange={setSelectedBranchId}
    >
      <div className="flex flex-col gap-6">
        <div>
          <h1 className="font-display text-2xl lg:text-3xl font-bold tracking-tight">
            Cài đặt &amp; Quản lý Đội ngũ
          </h1>
          <p className="mt-1 text-sm text-slate-500 dark:text-slate-400">
            Quản lý tài khoản nhân viên, cấu hình giọng đọc TTS và hồ sơ thương hiệu.
          </p>
        </div>

        {feedback && (
          <div className="rounded-xl border border-indigo-200 dark:border-indigo-800 bg-indigo-50 dark:bg-indigo-950/40 px-4 py-3 text-xs font-medium text-indigo-700 dark:text-indigo-300">
            {feedback}
          </div>
        )}

        <div className="inline-flex flex-wrap gap-2 rounded-2xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-1.5 self-start">
          <button
            type="button"
            onClick={() => setActiveTab('team')}
            className={`flex items-center gap-2 px-5 py-2.5 rounded-xl text-sm font-semibold transition-colors ${
              activeTab === 'team'
                ? 'bg-indigo-600 text-white shadow-xs'
                : 'text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800'
            }`}
          >
            <Users className="h-4 w-4" />
            <span>Thành viên &amp; Phân quyền</span>
          </button>
          <button
            type="button"
            onClick={() => setActiveTab('display')}
            className={`flex items-center gap-2 px-5 py-2.5 rounded-xl text-sm font-semibold transition-colors ${
              activeTab === 'display'
                ? 'bg-indigo-600 text-white shadow-xs'
                : 'text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800'
            }`}
          >
            <Tv className="h-4 w-4" />
            <span>Hồ sơ Tổ chức &amp; TTS</span>
          </button>
        </div>

        {activeTab === 'team' && (
          <div className="space-y-5">
            <div className="flex flex-col sm:flex-row items-stretch sm:items-center justify-between gap-3 rounded-2xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-4">
              <div className="relative flex-1 max-w-md">
                <Search className="absolute left-3 top-1/2 -translate-y-1/2 h-4 w-4 text-slate-400" />
                <input
                  type="text"
                  value={searchTerm}
                  onChange={(e) => setSearchTerm(e.target.value)}
                  placeholder="Tìm theo tên hoặc email nhân viên..."
                  className="w-full h-10 pl-9 pr-4 rounded-xl border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-950 text-sm"
                />
              </div>
              <button
                type="button"
                onClick={openAddModal}
                className="inline-flex items-center justify-center gap-2 rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-indigo-700"
              >
                <UserPlus className="h-4 w-4" />
                <span>+ Thêm thành viên mới</span>
              </button>
            </div>

            <div className="rounded-2xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 overflow-hidden">
              {filteredMembers.length > 0 ? (
                <div className="overflow-x-auto">
                  <table className="w-full text-left text-sm">
                    <thead>
                      <tr className="bg-slate-50 dark:bg-slate-800 text-xs uppercase text-slate-500">
                        <th className="py-3.5 px-5">Nhân sự</th>
                        <th className="py-3.5 px-4">Vai trò</th>
                        <th className="py-3.5 px-4">Trạng thái</th>
                        <th className="py-3.5 px-5 text-right">Thao tác</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                      {filteredMembers.map((m) => (
                        <tr key={m.id}>
                          <td className="py-3.5 px-5">
                            <div className="font-semibold">{m.displayName}</div>
                            <div className="text-xs text-slate-500">{m.email}</div>
                          </td>
                          <td className="py-3.5 px-4 text-xs font-bold">{m.role}</td>
                          <td className="py-3.5 px-4 text-xs">
                            {m.isActive ? 'Đang hoạt động' : 'Đã tạm khóa'}
                          </td>
                          <td className="py-3.5 px-5 text-right text-xs">
                            {m.role !== 'OWNER' && (
                              <button
                                type="button"
                                onClick={() => handleToggleUserStatus(m)}
                                className="text-indigo-600 font-semibold hover:underline"
                              >
                                {m.isActive ? 'Khóa tài khoản' : 'Mở khóa'}
                              </button>
                            )}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              ) : (
                <div className="py-12 text-center text-slate-400">
                  <Users className="mx-auto h-9 w-9 mb-2 opacity-40" />
                  <p className="text-sm font-semibold text-slate-600 dark:text-slate-300">Chưa có thành viên nào</p>
                </div>
              )}
            </div>
          </div>
        )}

        {activeTab === 'display' && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            <div className="lg:col-span-7 rounded-2xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-6 space-y-5">
              <form onSubmit={handleSaveOrg} className="space-y-3.5">
                <h2 className="font-display text-lg font-bold">Thông tin Tổ chức ({org?.name})</h2>
                <div>
                  <label className="block text-xs font-semibold mb-1">Tên doanh nghiệp</label>
                  <input
                    type="text"
                    required
                    value={orgNameInput}
                    onChange={(e) => setOrgNameInput(e.target.value)}
                    className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-950 text-sm"
                  />
                </div>
                <div>
                  <label className="block text-xs font-semibold mb-1">Múi giờ (IANA Timezone)</label>
                  <input
                    type="text"
                    required
                    value={orgTimezoneInput}
                    onChange={(e) => setOrgTimezoneInput(e.target.value)}
                    className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-950 text-sm font-mono"
                  />
                </div>
                <button
                  type="submit"
                  className="rounded-xl bg-indigo-600 px-4 py-2 text-xs font-semibold text-white hover:bg-indigo-700"
                >
                  Lưu hồ sơ tổ chức
                </button>
              </form>

              <div className="pt-4 border-t border-slate-100 dark:border-slate-800 space-y-3">
                <div className="flex items-center justify-between">
                  <div className="flex items-center gap-2">
                    <BellRing className="h-4 w-4 text-amber-500" />
                    <span className="text-xs font-semibold">Chuông Ding Dong gọi số</span>
                  </div>
                  <span className="text-xs font-semibold text-emerald-600">Luôn bật</span>
                </div>

                <label className="flex items-center justify-between cursor-pointer">
                  <div className="flex items-center gap-2">
                    <Mic className="h-4 w-4 text-indigo-600" />
                    <div>
                      <div className="text-xs font-semibold">Giọng đọc Text-to-Speech (TTS Tiếng Việt)</div>
                      <div className="text-[11px] text-slate-500">
                        Đồng bộ tức thì qua WebSocket tới TV Display của chi nhánh đang chọn
                      </div>
                    </div>
                  </div>
                  <input
                    type="checkbox"
                    checked={ttsEnabled}
                    onChange={(e) => handleToggleTts(e.target.checked)}
                    className="h-5 w-5 rounded text-indigo-600"
                  />
                </label>

                <div className="flex items-center gap-2 p-2.5 rounded-xl border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-950 text-xs text-slate-500">
                  <Copy className="h-3.5 w-3.5 shrink-0" />
                  <span>Secret URL TV Display (M8) sẽ cấp trực tiếp tại đây sau khi hoàn thiện Module M8.</span>
                </div>
              </div>
            </div>

            <div className="lg:col-span-5 rounded-2xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-6 space-y-4">
              <h2 className="font-display text-base font-bold">Logo tổ chức trên TV &amp; Check-in</h2>
              <p className="text-xs text-slate-500">Hỗ trợ JPG, PNG, SVG tối đa 2MB.</p>
              {org?.logoUrl && (
                <div className="text-xs font-mono text-indigo-600 break-all">Logo hiện tại: {org.logoUrl}</div>
              )}
              <label className="flex flex-col items-center justify-center gap-2 rounded-xl border border-dashed border-slate-300 dark:border-slate-700 p-8 text-center cursor-pointer hover:bg-slate-50 dark:hover:bg-slate-800/50">
                <Upload className="h-6 w-6 text-indigo-600" />
                <span className="text-xs font-semibold">Chọn ảnh Logo để tải lên</span>
                <input
                  type="file"
                  accept="image/png,image/jpeg,image/svg+xml"
                  onChange={handleLogoUpload}
                  className="hidden"
                />
              </label>
            </div>
          </div>
        )}
      </div>

      {addModalOpen && (
        <div className="fixed inset-0 z-50 bg-slate-900/40 flex items-center justify-center p-4">
          <div className="w-full max-w-md rounded-2xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-900 p-6 shadow-xl">
            <div className="flex items-center justify-between mb-4">
              <h3 className="font-display font-bold text-base">Thêm thành viên mới</h3>
              <button type="button" onClick={() => setAddModalOpen(false)} className="text-slate-400">
                <X className="h-4 w-4" />
              </button>
            </div>
            <form onSubmit={handleCreateMember} className="space-y-3.5">
              <div>
                <label className="block text-xs font-semibold mb-1">Tên hiển thị *</label>
                <input
                  type="text"
                  required
                  value={newName}
                  onChange={(e) => setNewName(e.target.value)}
                  placeholder="Nhập tên nhân viên..."
                  className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">Email đăng nhập *</label>
                <input
                  type="email"
                  required
                  value={newEmail}
                  onChange={(e) => setNewEmail(e.target.value)}
                  placeholder="nhanvien@cuahang.vn"
                  className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">Mật khẩu (tối thiểu 8 ký tự, gồm chữ &amp; số) *</label>
                <input
                  type="password"
                  required
                  minLength={8}
                  value={newPassword}
                  onChange={(e) => setNewPassword(e.target.value)}
                  placeholder="••••••••"
                  className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-sm"
                />
              </div>
              <div>
                <label className="block text-xs font-semibold mb-1">Vai trò *</label>
                <select
                  value={newRole}
                  onChange={(e) => setNewRole(e.target.value as UserRole)}
                  className="w-full h-10 px-3 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-950 text-sm"
                >
                  <option value="STAFF">Nhân viên trực quầy (STAFF)</option>
                  <option value="MANAGER">Quản lý chi nhánh (MANAGER)</option>
                </select>
              </div>
              <div>
                <span className="block text-xs font-semibold mb-1">Chi nhánh phân công *</span>
                <div className="space-y-1 max-h-32 overflow-y-auto">
                  {branches.map((b) => (
                    <label key={b.id} className="flex items-center gap-2 text-xs">
                      <input
                        type="checkbox"
                        checked={newBranchIds.includes(b.id)}
                        onChange={(e) =>
                          setNewBranchIds((prev) =>
                            e.target.checked ? [...prev, b.id] : prev.filter((id) => id !== b.id),
                          )
                        }
                      />
                      <span>{b.name}</span>
                    </label>
                  ))}
                </div>
              </div>
              <div className="pt-2 flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setAddModalOpen(false)}
                  className="px-4 py-2 rounded-xl border border-slate-200 dark:border-slate-700 text-xs font-semibold"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  className="px-5 py-2 rounded-xl bg-indigo-600 text-white text-xs font-semibold"
                >
                  Tạo tài khoản
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </DashboardLayout>
  );
}
