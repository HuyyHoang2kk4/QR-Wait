import { useCallback, useEffect, useState } from 'react';
import { axiosClient } from './axiosClient';
import { ApiResponse, BranchDto } from './types';

const SELECTED_BRANCH_KEY = 'qrwait_selected_branch_id';

export function useBranchSelection() {
  const [branches, setBranches] = useState<BranchDto[]>([]);
  const [selectedBranchId, setSelectedBranchIdState] = useState<string>(() => {
    return localStorage.getItem(SELECTED_BRANCH_KEY) || '';
  });
  const [loadingBranches, setLoadingBranches] = useState(true);

  const loadBranches = useCallback(async () => {
    setLoadingBranches(true);
    try {
      const res = await axiosClient.get<ApiResponse<BranchDto[]>>('/branches');
      const list = res.data.data;
      setBranches(list);
      setSelectedBranchIdState((prev) => {
        const valid = list.some((b) => b.id === prev);
        const next = valid ? prev : list[0]?.id || '';
        if (next) {
          localStorage.setItem(SELECTED_BRANCH_KEY, next);
        }
        return next;
      });
    } finally {
      setLoadingBranches(false);
    }
  }, []);

  useEffect(() => {
    loadBranches().catch(() => setLoadingBranches(false));
  }, [loadBranches]);

  const setSelectedBranchId = (branchId: string) => {
    setSelectedBranchIdState(branchId);
    localStorage.setItem(SELECTED_BRANCH_KEY, branchId);
  };

  const selectedBranch = branches.find((b) => b.id === selectedBranchId) ?? branches[0] ?? null;

  return {
    branches,
    selectedBranch,
    selectedBranchId: selectedBranch?.id || '',
    setSelectedBranchId,
    loadingBranches,
    reloadBranches: loadBranches,
  };
}
