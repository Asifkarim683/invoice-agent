export type UserRole = 'USER' | 'REVIEWER' | 'ADMIN';

export type InvoiceStatus =
  | 'UPLOADED'
  | 'PROCESSING'
  | 'NEEDS_REVIEW'
  | 'AUTO_APPROVED'
  | 'APPROVED'
  | 'REJECTED'
  | 'FAILED';

export type ValidationSeverity = 'BLOCKING' | 'WARNING' | 'INFO';

export interface UserDto {
  id: string;
  fullName: string;
  email: string;
  role: UserRole;
  isActive: boolean;
  createdAt: string;
}

export interface TokenResponse {
  accessToken: string;
  expiresInSeconds: number;
  user: UserDto;
}

export interface ApiErrorBody {
  timestamp?: string;
  status?: number;
  code?: string;
  message?: string;
  traceId?: string;
}

export interface CategoryDto {
  id: string;
  name: string;
  description: string | null;
  isActive: boolean;
}

export interface UploadResultDto {
  filename: string;
  accepted: boolean;
  invoiceId: string | null;
  reason: string | null;
}

export interface InvoiceSummaryDto {
  id: string;
  status: InvoiceStatus;
  vendorName: string | null;
  invoiceNumber: string | null;
  invoiceDate: string | null;
  totalAmount: number | null;
  currency: string | null;
  categoryName: string | null;
  overallConfidence: number | null;
  uploadedByName: string;
  createdAt: string;
  blockingIssuesCount: number;
}

export interface InvoicePageDto {
  content: InvoiceSummaryDto[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface LineItemDto {
  lineNo: number;
  description: string;
  quantity: number | null;
  unitPrice: number | null;
  lineTotal: number;
  categoryId: string | null;
  categoryConfidence: number | null;
}

export interface ValidationResultDto {
  ruleCode: string;
  severity: ValidationSeverity;
  passed: boolean;
  message: string;
}

export interface InvoiceDetailDto extends InvoiceSummaryDto {
  dueDate: string | null;
  subtotal: number | null;
  taxAmount: number | null;
  fieldConfidence: Record<string, number> | null;
  statusReason: string | null;
  lineItems: LineItemDto[];
  validationResults: ValidationResultDto[];
  version: number;
  uploadedById: string;
  mimeType: string;
  originalFilename: string;
}

export interface InvoiceHistoryItemDto {
  timestamp: string;
  source: string;
  actor: string;
  title: string;
  details: string;
}

export interface CorrectionLineItemRequest {
  lineNo?: number;
  description: string;
  quantity: number | null;
  unitPrice: number | null;
  lineTotal: number;
  categoryId: string | null;
}

export interface CorrectionRequest {
  version: number;
  vendorName: string | null;
  invoiceNumber: string | null;
  invoiceDate: string | null;
  dueDate: string | null;
  currency: string | null;
  subtotal: number | null;
  taxAmount: number | null;
  totalAmount: number | null;
  lineItems: CorrectionLineItemRequest[];
}

export interface DashboardCategorySpend {
  categoryId: string | null;
  category: string;
  amount: number;
}

export interface DashboardMonthlySpend {
  month: string;
  amount: number;
}

export interface DashboardVendorSpend {
  vendor: string;
  amount: number;
  invoiceCount: number;
}

export interface DashboardSummaryDto {
  month: string;
  totalSpend: number;
  invoicesProcessed: number;
  awaitingReview: number;
  autoApprovedRate: number;
  spendByCategory: DashboardCategorySpend[];
  spendByMonth: DashboardMonthlySpend[];
  topVendors: DashboardVendorSpend[];
}

export interface MonthlyReportSummaryJson {
  period: string;
  currency: string;
  totalSpend: number;
  previousMonthSpend: number;
  approvedCount: number;
  autoApprovedCount: number;
  needsReviewCount: number;
  rejectedCount: number;
  byCategory: Array<{ category: string; amount: number; invoiceCount: number }>;
  topVendors: Array<{ vendor: string; amount: number; invoiceCount: number }>;
}

export interface MonthlyReportDto {
  period: string;
  summary: MonthlyReportSummaryJson;
  narrative: string | null;
  createdAt: string;
}

export type AuditActorType = 'USER' | 'AGENT' | 'SYSTEM';

export interface AuditEntryDto {
  id: number;
  actorType: AuditActorType;
  actorId: string | null;
  action: string;
  entityType: string | null;
  entityId: string | null;
  details: Record<string, unknown> | null;
  createdAt: string;
}
