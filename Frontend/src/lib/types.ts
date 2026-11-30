export type UserRole = 'SUPER_ADMIN' | 'OWNER' | 'MANAGER' | 'STAFF';

export type QueueStatus = 'OPEN' | 'PAUSED' | 'CLOSED';

export type TicketStatus =
  | 'WAITING'
  | 'CALLED'
  | 'SERVING'
  | 'COMPLETED'
  | 'NO_SHOW'
  | 'CANCELLED'
  | 'EXPIRED';

export interface ApiResponse<T> {
  success: boolean;
  data: T;
  timestamp: string;
}

export interface ApiErrorResponse {
  success: false;
  errorCode: string;
  message: string;
  details?: Record<string, unknown>;
  timestamp: string;
}

export interface UserSummary {
  id: string;
  organizationId: string | null;
  displayName: string;
  email: string;
  role: UserRole;
  isActive: boolean;
  branchIds: string[];
}

export interface AuthResponse {
  accessToken: string;
  refreshToken: string;
  user: UserSummary;
}

export interface OrganizationDto {
  id: string;
  name: string;
  logoUrl: string | null;
  timezone: string;
  isActive: boolean;
  createdAt: string;
}

export interface BranchDto {
  id: string;
  organizationId: string;
  name: string;
  address: string;
  latitude: number;
  longitude: number;
  isGeoEnabled: boolean;
  gpsRadiusMeters: number;
  ttsEnabled: boolean;
  isActive: boolean;
  createdAt: string;
}

export interface QueueDto {
  id: string;
  branchId: string;
  name: string;
  prefix: string;
  avgServiceMinutes: number;
  minPartySize: number;
  maxPartySize: number;
  status: QueueStatus;
  qrToken: string;
  rotateQrOnSession: boolean;
  currentSequence: number;
  createdAt: string;
}

export interface CounterDto {
  id: string;
  branchId: string;
  name: string;
  isActive: boolean;
  queueIds: string[];
  createdAt: string;
}

export interface QueueSessionDto {
  id: string;
  queueId: string;
  sessionNumber: number;
  status: 'ACTIVE' | 'CLOSED';
  startedAt: string;
  endedAt: string | null;
  newQrToken: string | null;
}

export interface CheckinContextDto {
  queueId: string;
  queueName: string;
  queuePrefix: string;
  queueStatus: QueueStatus;
  branchId: string;
  branchName: string;
  branchAddress: string;
  organizationName: string;
  logoUrl: string | null;
  isGeoEnabled: boolean;
  gpsRadiusMeters: number;
  minPartySize: number;
  maxPartySize: number;
  waitingCount: number;
  activeCountersCount: number;
  estimatedWaitMinutes: number | null;
  activeTicketId: string | null;
}

export interface TicketDetailDto {
  id: string;
  queueId: string;
  queueName: string;
  branchId: string;
  branchName: string;
  ticketNumber: string;
  sequenceNumber: number;
  displayName: string;
  notes: string | null;
  partySize: number;
  status: TicketStatus;
  counterName: string | null;
  recallCount: number;
  isAcknowledged: boolean;
  isRestored: boolean;
  aheadCount: number;
  activeCountersCount: number;
  estimatedWaitMinutes: number | null;
  createdAt: string;
  calledAt: string | null;
  servingAt: string | null;
  completedAt: string | null;
  noshowAt: string | null;
  cancelScheduledAt: string | null;
  cancelledAt: string | null;
  cancellationReason: string | null;
  serverNow: string;
  version: number;
}

export interface TicketStaffDto {
  id: string;
  queueId: string;
  ticketNumber: string;
  sequenceNumber: number;
  displayName: string;
  notes: string | null;
  partySize: number;
  isWalkin: boolean;
  status: TicketStatus;
  counterId: string | null;
  counterName: string | null;
  recallCount: number;
  lastRecalledAt: string | null;
  isAcknowledged: boolean;
  isRestored: boolean;
  createdAt: string;
  calledAt: string | null;
  servingAt: string | null;
  noshowAt: string | null;
  cancelScheduledAt: string | null;
  serverNow: string;
  version: number;
}

export interface StaffQueueStateDto {
  queueId: string;
  queueName: string;
  queueStatus: QueueStatus;
  currentSequence: number;
  currentCounterTicket: TicketStaffDto | null;
  waitingList: TicketStaffDto[];
  noshowList: TicketStaffDto[];
}

export interface QrRotateResponse {
  queueId: string;
  qrToken: string;
  checkinUrl: string;
}
