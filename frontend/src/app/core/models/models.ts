// Types that mirror the JSON returned by the backend services.

export interface PageInfo { size: number; number: number; totalElements: number; totalPages: number; }
/** Spring page. Some services wrap the counters in `page`, others put them at the top level. */
export interface PageResponse<T> {
  content: T[];
  page?: PageInfo;
  totalElements?: number;
  totalPages?: number;
  number?: number;
  size?: number;
}
export interface Paged<T> { items: T[]; total: number; page: number; size: number; pages: number; }

export interface ApiError {
  timestamp?: string; status: number; code: string; message: string; path?: string;
  details?: Record<string, string>;
}

// ---- auth / users ----
export interface UserSummary {
  id: string; username: string; fullName: string; language: string; roles: string[]; permissions: string[];
  /** Working branch (null = All branches, head office only), assigned branch, and head office flag. */
  branchId: string | null; homeBranchId: string | null; headOffice: boolean;
}
export interface TokenResponse {
  accessToken: string; refreshToken: string; tokenType: string; expiresIn: number;
  mustChangePassword: boolean; user: UserSummary;
}
export interface UserDto {
  id: string; username: string; email: string; fullName: string; phone: string | null; language: string;
  active: boolean; branchId: string; roles: string[]; createdAt: string;
}
export interface UserAssignment { id: string; branchId: string; startedAt: string; endedAt: string | null; changedBy: string | null; reason: string | null; }
export interface RoleDto { id: string; name: string; description: string | null; systemRole: boolean; permissions: string[]; }
export interface PermissionDto { code: string; module: string; description: string; }

// ---- products ----
export type ProductStatus = 'ACTIVE' | 'INACTIVE';
export interface ProductDto {
  id: string; sku: string; barcode: string | null; name: string; description: string | null;
  categoryId: string; categoryName: string; supplierId: string | null; supplierName: string | null;
  purchasePrice: number; sellingPrice: number; imageUrl: string | null; status: ProductStatus;
  createdAt: string; updatedAt: string;
  /** Price override of the working branch (null = none, or All branches mode). */
  branchPrice: number | null; effectivePrice: number; inBranch: boolean;
  wholesalePrice: number | null; priceTiers: PriceTier[];
  /** WHOLESALE: bought and held in cases of unitsPerCase units; casePrice and caseCost are per case. */
  productType: ProductType; unitsPerCase: number | null; casePrice: number | null; caseCost: number | null;
}
export interface BranchAssignment { productId: string; branchId: string; priceOverride: number | null; active: boolean; }
export interface ProductRequest {
  sku?: string; barcode: string | null; name: string; description: string | null; categoryId?: string;
  supplierId: string | null; imageUrl: string | null;
  /** Per single unit. Wholesale products may leave them out: they default to the case value divided by the units. */
  purchasePrice: number | null; sellingPrice: number | null;
  wholesalePrice?: number | null; priceTiers?: PriceTier[];
  productType?: ProductType; unitsPerCase?: number | null; casePrice?: number | null; caseCost?: number | null;
}
export type ProductType = 'RETAIL' | 'WHOLESALE';
export interface PriceTier { minQuantity: number; unitPrice: number; }
export interface CategoryDto { id: string; name: string; description: string | null; parentId: string | null; active: boolean; }
export interface CategoryNode { id: string; name: string; description: string | null; active: boolean; children: CategoryNode[]; }
export interface SupplierDto {
  id: string; name: string; contactName: string | null; email: string | null; phone: string | null;
  address: string | null; active: boolean;
  taxId?: string | null; currency?: string | null; paymentTermsDays?: number; notes?: string | null;
}

// ---- inventory ----
export type StockStatus = 'IN_STOCK' | 'LOW_STOCK' | 'OUT_OF_STOCK';
export type MovementType = 'STOCK_IN' | 'STOCK_OUT' | 'ADJUSTMENT' | 'SALE' | 'RETURN' | 'TRANSFER_OUT' | 'TRANSFER_IN'
  | 'CASE_STOCK_IN' | 'CASE_ADJUSTMENT' | 'CONVERSION_OUT' | 'CONVERSION_IN';
export type TransferStatus = 'REQUESTED' | 'APPROVED' | 'RECEIVED' | 'REJECTED' | 'CANCELLED';
export interface TransferLine { productId: string; sku: string; productName: string; quantity: number; receivedQuantity: number | null; unitCost: number | null; }
export interface TransferDto {
  id: string; number: string; fromBranchId: string; toBranchId: string; status: TransferStatus; notes: string | null;
  rejectReason: string | null; requestedBy: string | null; requestedAt: string; approvedBy: string | null; approvedAt: string | null;
  receivedBy: string | null; receivedAt: string | null; lines: TransferLine[];
}
export interface StockItemDto {
  branchId: string; productId: string; sku: string; productName: string; active: boolean; quantityOnHand: number;
  reservedQuantity: number; availableQuantity: number; minStockLevel: number; averageCost: number;
  stockValue: number; status: StockStatus;
  /** quantityOnHand counts single units; for WHOLESALE products caseOnHand counts cases and caseUnits what they represent in units. */
  productType: ProductType; unitsPerCase: number | null; caseOnHand: number; caseUnits: number; caseAverageCost: number; caseAvailable: number;
}
export interface MovementDto {
  id: string; branchId: string; productId: string; sku: string; type: MovementType; quantityDelta: number; unitCost: number | null;
  balanceAfter: number; reference: string | null; reason: string | null; performedBy: string | null; createdAt: string;
  /** What quantityDelta and balanceAfter count: single units or cases. */
  unit: 'UNIT' | 'CASE';
}
export interface ConversionDto {
  id: string; number: string; branchId: string; productId: string; sku: string; productName: string;
  casesConverted: number; unitsPerCase: number; unitsAdded: number; wholesaleBefore: number; wholesaleAfter: number;
  retailBefore: number; retailAfter: number; performedBy: string; createdAt: string; notes: string | null;
  /** True when the server recognised a repeated request and returned the first result. */
  replayed: boolean;
}
export interface InventoryDashboard {
  totalProducts: number; totalStockUnits: number; lowStockProducts: number; outOfStockProducts: number;
  inventoryValue: number; recentMovements: MovementDto[];
}

// ---- customers ----
export type PriceLevel = 'RETAIL' | 'WHOLESALE';
export type CustomerType = 'INDIVIDUAL' | 'BUSINESS';
export interface CustomerDto {
  id: string; customerNumber: string; type: CustomerType; displayName: string; firstName: string | null;
  lastName: string | null; companyName: string | null; email: string | null; phone: string | null;
  addressLine: string | null; city: string | null; state: string | null; postalCode: string | null;
  country: string | null; notes: string | null; active: boolean; totalSpent: number; orderCount: number;
  lastPurchaseAt: string | null; createdAt: string; priceLevel: PriceLevel;
}
export interface CustomerRequest {
  type: CustomerType; firstName: string | null; lastName: string | null; companyName: string | null;
  email: string | null; phone: string | null; addressLine: string | null; city: string | null;
  state: string | null; postalCode: string | null; country: string | null; notes: string | null;
  priceLevel?: PriceLevel;
}

// ---- sales ----
export type SaleStatus = 'PENDING_STOCK' | 'AWAITING_PAYMENT' | 'AWAITING_CLEARANCE' | 'PAID' | 'COMPLETED'
  | 'CANCELLED' | 'STOCK_FAILED' | 'EXPIRED' | 'COMMIT_FAILED';
export interface CatalogItem { productId: string; sku: string; barcode: string | null; name: string; sellingPrice: number; tiers?: PriceTier[];
  /** Wholesale products only: the case price and units per case (null when not sellable by the case). */
  productType?: ProductType; unitsPerCase?: number | null; casePrice?: number | null;
  imageUrl?: string | null; }
export interface SaleLine {
  lineNo: number; productId: string; sku: string; productName: string; quantity: number; unitPrice: number;
  lineTotal: number; returnedQuantity: number;
  /** UNIT (default) or CASE: quantity and unitPrice are per that unit. */
  unit?: 'UNIT' | 'CASE'; unitsPerCase?: number | null;
}
export interface SaleDto {
  id: string; saleNumber: string; status: SaleStatus; customerId: string | null; customerName: string | null;
  subtotal: number; discountAmount: number; taxAmount: number; total: number; refundedAmount: number;
  notes: string | null; cashierName: string; failureReason: string | null; cancelReason: string | null;
  createdAt: string; completedAt: string | null; lines: SaleLine[]; onCredit?: boolean; creditDueDate?: string | null;
}
export interface SaleSummary {
  id: string; saleNumber: string; status: SaleStatus; customerName: string | null; total: number;
  cashierName: string; createdAt: string; branchId?: string;
}
export interface Receipt {
  storeName: string; storeAddress: string; storePhone: string; saleNumber: string; status: SaleStatus;
  date: string; cashier: string; customer: string | null; lines: SaleLine[]; subtotal: number;
  discountAmount: number; taxAmount: number; total: number; onCredit?: boolean; creditDueDate?: string | null;
}
export interface CreateSaleRequest {
  customerId: string | null; items: { productId: string; quantity: number; unit?: 'UNIT' | 'CASE' }[]; discountAmount: number; notes: string | null;
}
export type ReturnStatus = 'REFUND_PENDING' | 'REFUNDED' | 'REFUND_FAILED';
export interface ReturnDto {
  id: string; saleId: string; amount: number; reason: string; status: ReturnStatus; failureReason: string | null;
  createdByName: string; createdAt: string; lines: { productId: string; quantity: number; unit?: 'UNIT' | 'CASE' }[];
}

// ---- payments ----
export type PaymentMethod = 'CASH' | 'CHECK' | 'CREDIT_CARD' | 'DEBIT_CARD';
export type PaymentStatus = 'PENDING' | 'AWAITING_CLEARANCE' | 'SUCCEEDED' | 'FAILED' | 'CANCELLED' | 'BOUNCED'
  | 'PARTIALLY_REFUNDED' | 'REFUNDED';
export interface PaymentDto {
  id: string; saleId: string; method: PaymentMethod; status: PaymentStatus; amount: number; refundedAmount: number;
  cashTendered: number | null; cashChange: number | null; checkNumber: string | null; checkBank: string | null;
  checkPayer: string | null; cardFunding: string | null; failureReason: string | null; createdByName: string;
  createdAt: string; completedAt: string | null; clientSecret: string | null; publishableKey: string | null;
}
export interface RefundDto { id: string; paymentId: string; returnId: string | null; amount: number; reason: string; createdAt: string; }
export interface AccountDto {
  saleId: string; saleNumber: string; total: number; received: number; awaitingClearance: number;
  pendingCard: number; remaining: number; state: string; payments: PaymentDto[]; refunds: RefundDto[];
}
export interface CreatePaymentRequest {
  saleId: string; method: PaymentMethod; amount: number; cashTendered?: number | null;
  checkNumber?: string | null; checkBank?: string | null; checkPayer?: string | null;
}

// ---- reports ----
export type ReportType = 'WEEKLY' | 'MONTHLY' | 'ANNUAL' | 'CUSTOM';
export type ReportStatus = 'GENERATING' | 'READY' | 'FAILED';
export interface ReportFile { format: string; filename: string; sizeBytes: number; }
export interface ReportDto {
  id: string; type: ReportType; periodStart: string; periodEnd: string; status: ReportStatus;
  origin: 'SCHEDULED' | 'MANUAL'; language: string; title: string; headerName: string | null;
  /** null = the overall report (every branch, in the business currency). */
  branchId: string | null; branchName: string | null; currency: string; summary: Record<string, string>;
  error: string | null; createdAt: string; generatedAt: string | null; notifiedAt: string | null; files: ReportFile[];
}
export interface GenerateReportRequest {
  type: ReportType; startDate?: string | null; endDate?: string | null; referenceDate?: string | null; language?: string;
  /** Header template to print; empty = the default header (if one exists). */
  headerId?: string | null;
}
export interface RecipientDto {
  id: string; email: string; name: string; language: string; weekly: boolean; monthly: boolean; annual: boolean;
  active: boolean;
}
export type RecipientRequest = Omit<RecipientDto, 'id'>;
export interface ReportHeaderDto {
  id: string; name: string; companyName: string; tagline: string | null; address: string | null; contact: string | null;
  footerText: string | null; accentColor: string; isDefault: boolean; updatedAt: string;
}
export type ReportHeaderRequest = Omit<ReportHeaderDto, 'id' | 'updatedAt'>;

// ---- notifications ----
export type NotificationStatus = 'PENDING' | 'SENDING' | 'SENT' | 'FAILED' | 'CANCELLED' | 'SKIPPED' | string;
export interface NotificationDto {
  id: string; type: 'REPORT' | 'LOW_STOCK' | 'RECEIPT' | 'REFUND' | 'TEST'; status: NotificationStatus;
  recipientEmail: string; recipientName: string | null; language: string; subject: string; relatedId: string | null;
  hasAttachments: boolean; attempts: number; lastError: string | null; createdAt: string;
  nextAttemptAt: string | null; sentAt: string | null; bodyHtml: string | null;
}

// ---- customer credit ----
export type CreditStatus = 'ACTIVE' | 'SUSPENDED' | 'CLOSED';
export type CreditPaymentMethod = 'CASH' | 'CHECK' | 'CREDIT_CARD' | 'DEBIT_CARD';
export type CreditPaymentStatus = 'PENDING' | 'SUCCEEDED' | 'FAILED';
export type CreditTransactionType =
  'ACCOUNT_OPENED' | 'LIMIT_CHANGE' | 'PURCHASE' | 'REPAYMENT' | 'REVERSAL' | 'STATUS_CHANGE' | 'PAYMENT_FAILED' | 'WRITE_OFF';
export interface CreditAccount {
  id: string; accountNumber: string; customerId: string; customerName: string; creditLimit: number; outstanding: number;
  available: number; totalCreditUsed: number; totalRepaid: number; utilizationPercent: number; status: CreditStatus;
  approvedAt: string; expiresOn: string | null; expired: boolean; approvedBy: string; notes: string | null; createdAt: string;
}
export interface CreditBalance {
  accountId: string; customerId: string; customerName: string; status: CreditStatus; creditLimit: number;
  outstanding: number; available: number; utilizationPercent: number; canPurchase: boolean;
}
export interface CreditPurchaseLine { sku: string; name: string; quantity: number; unitPrice: number; }
export interface CreditPurchase {
  id: string; saleId: string; saleNumber: string; amount: number; remaining: number; status: 'OPEN' | 'PAID' | 'REVERSED' | 'WRITTEN_OFF';
  purchasedAt: string; dueDate: string; overdue: boolean; lines: CreditPurchaseLine[]; writtenOff?: number; writeOffReason?: string | null;
}
export interface CreditPayment {
  id: string; reference: string; accountId: string; customerId: string; amount: number; method: CreditPaymentMethod;
  status: CreditPaymentStatus; fullPayment: boolean; checkNumber: string | null; checkBank: string | null;
  failureReason: string | null; remainingAfter: number | null; createdByName: string; createdAt: string; completedAt: string | null;
}
export interface CreditTransaction {
  id: string; type: CreditTransactionType; amount: number; outstandingAfter: number; availableAfter: number;
  limitAfter: number; statusAfter: CreditStatus; referenceNumber: string | null; description: string | null;
  createdByName: string; createdAt: string;
}
export interface CreditStatement {
  account: CreditAccount; from: string; to: string; openingBalance: number; totalPurchases: number; totalRepayments: number;
  closingBalance: number; entries: CreditTransaction[]; purchases: CreditPurchase[]; payments: CreditPayment[]; generatedAt: string; totalWrittenOff?: number;
}
export interface ReceivableAgingRow {
  accountId: string | null; customerId: string | null; customerName: string | null; notDue: number; days1to30: number;
  days31to60: number; days61to90: number; over90: number; total: number; purchases: number;
}
export interface ReceivableAging { asOf: string; allBranches: boolean; customers: ReceivableAgingRow[]; totals: ReceivableAgingRow; }
export interface CreditSettings { paymentTermDays: number; reminderDaysBefore: number; remindersEnabled: boolean; updatedAt: string | null; updatedBy: string | null; }
export interface CreditCustomerOption { customerId: string; customerNumber: string; displayName: string; }
export interface CreditDashRow {
  accountId: string; customerId: string; customerName: string; creditLimit: number; outstanding: number; available: number;
  utilizationPercent: number; status: CreditStatus;
}
export interface CreditDashboard {
  totalApprovedCredit: number; totalCreditUsed: number; totalOutstanding: number; totalAvailable: number;
  totalPaymentsReceived: number; activeAccounts: number; suspendedAccounts: number; customersWithBalance: number;
  customersFullyRepaid: number; customersNearLimit: number; overdueAccounts: number; overdueAmount: number;
  withBalance: CreditDashRow[]; fullyRepaid: CreditDashRow[]; suspended: CreditDashRow[]; nearLimit: CreditDashRow[];
}
export interface CreditPaymentRequest {
  accountId: string; amount: number | null; full: boolean; method: CreditPaymentMethod; checkNumber: string | null; checkBank: string | null;
}

// ---- Branches (Phase 13)
export type BusinessMode = 'RETAIL' | 'WHOLESALE' | 'MIXED';
export interface Business { name: string; mode: BusinessMode; multiBranch: boolean; defaultCurrency: string; }
export interface Branch { id: string; code: string; name: string; address: string | null; phone: string | null; currency: string; main: boolean; active: boolean; }
export interface ExchangeRate { id: string; fromCurrency: string; toCurrency: string; rate: number; effectiveDate: string; }
export interface BranchContext { business: Business; showBranches: boolean; branches: Branch[]; }

// ---- purchasing (Phase 14b) ----
export type PoStatus = 'DRAFT' | 'PENDING_APPROVAL' | 'APPROVED' | 'PARTIALLY_RECEIVED' | 'RECEIVED' | 'CLOSED' | 'REJECTED' | 'CANCELLED';
export interface PoLineDto {
  id: string; lineNo: number; productId: string; sku: string; name: string; quantityOrdered: number; quantityReceived: number;
  unitCost: number; lineTotal: number;
}
export interface PoApprovalDto { step: 'BRANCH' | 'HEAD_OFFICE'; decision: 'APPROVED' | 'REJECTED'; byName: string | null; at: string; comment: string | null; }
export interface PoReceiptDto {
  id: string; number: string; receivedByName: string | null; receivedAt: string; poCurrency: string; branchCurrency: string;
  rate: number; notes: string | null; lines: { sku: string; name: string; quantity: number; unitCost: number; unitCostBranch: number }[];
}
export interface PurchaseOrderSummary {
  id: string; number: string; branchId: string; supplierName: string; currency: string; status: PoStatus; orderDate: string;
  expectedDate: string | null; subtotal: number; currentStep: string | null; createdByName: string | null;
}
export interface PurchaseOrderDto {
  id: string; number: string; branchId: string; supplierId: string; supplierName: string; currency: string; status: PoStatus;
  orderDate: string; expectedDate: string | null; notes: string | null; subtotal: number; totalConverted: number | null;
  steps: string[]; currentStep: string | null; createdByName: string | null; createdAt: string; submittedAt: string | null;
  lines: PoLineDto[]; approvals: PoApprovalDto[]; receipts: PoReceiptDto[];
}
export interface PoRequest { supplierId: string; expectedDate: string | null; notes: string | null; lines: { productId: string; quantity: number; unitCost: number | null }[]; }
export interface OrderableProduct { productId: string; sku: string; name: string; purchasePrice: number | null; }
export interface PoPolicy { tier1Limit: number; tier2Limit: number; allowSelfApproval: boolean; currency: string; }


// ---- accounts payable ----
export type BillStatus = 'OPEN' | 'PARTIALLY_PAID' | 'PAID' | 'VOID';
export type SupplierPayMethod = 'CASH' | 'CHECK' | 'BANK_TRANSFER' | 'CARD';
export interface BillSummary {
  id: string; number: string; branchId: string; supplierId: string; supplierName: string; poNumber: string | null;
  supplierInvoiceNo: string; currency: string; invoiceDate: string; dueDate: string; total: number; amountPaid: number;
  outstanding: number; status: BillStatus; overdue: boolean; daysOverdue: number;
}
export interface BillPayment {
  id: string; number: string; amount: number; method: SupplierPayMethod; paidOn: string; reference: string | null;
  paidByName: string | null; voided: boolean; voidReason: string | null;
}
export interface BillDto {
  summary: BillSummary; poId: string | null; subtotal: number; tax: number; receivedValue: number | null;
  notes: string | null; voidReason: string | null; createdByName: string | null; createdAt: string; payments: BillPayment[];
}
export interface BillRequest {
  purchaseOrderId: string | null; supplierId: string | null; supplierInvoiceNo: string; currency: string | null;
  invoiceDate: string; dueDate: string | null; subtotal: number; tax: number | null; notes: string | null;
}
export interface BillableOrder {
  id: string; number: string; supplierId: string; supplierName: string; currency: string; receivedValue: number;
  billedSubtotal: number; paymentTermsDays: number;
}
export interface AgingRow {
  currency: string; supplierId: string | null; supplierName: string | null; notDue: number; days1to30: number;
  days31to60: number; days61to90: number; over90: number; total: number; bills: number;
}
export interface AgingDto { asOf: string; suppliers: AgingRow[]; totals: AgingRow[]; }

// ---- cash register (Phase 17) ----
export type ShiftStatus = 'OPEN' | 'CLOSED';
export interface CashRegister { id: string; branchId: string; name: string; active: boolean; }
export interface RegisterSettings { requireShiftForCash: boolean; varianceTolerance: number; }
export interface ShiftSummary {
  id: string; number: string; registerId: string; registerName: string; branchId: string; status: ShiftStatus;
  openedByName: string; openedAt: string; closedAt: string | null; countedCash: number | null; variance: number | null;
  reviewRequired: boolean; reviewed: boolean;
}
export interface CashMovement { id: string; type: 'PAID_IN' | 'PAID_OUT'; amount: number; reason: string; createdByName: string; createdAt: string; }
export interface ShiftDto {
  summary: ShiftSummary; openingFloat: number; cashSales: number; cashRefunds: number; paidIn: number; paidOut: number;
  expectedCash: number | null; closedByName: string | null; notes: string | null; reviewedByName: string | null;
  reviewedAt: string | null; reviewNote: string | null; movements: CashMovement[];
}

// ---- audit ----
export type AuditOutcome = 'SUCCESS' | 'FAILURE' | 'DENIED';
export interface AuditRecord {
  seq: number; id: string; occurredAt: string; service: string | null; module: string; action: string;
  entityType: string | null; entityId: string | null; entityLabel: string | null; outcome: AuditOutcome;
  sensitivity: string; actorUserId: string | null; actorName: string | null; branchId: string | null;
  ipAddress: string | null; correlationId: string | null; causedBy: string | null; reason: string | null;
  summary: string | null; before: Record<string, unknown> | null; after: Record<string, unknown> | null;
  metadata: Record<string, unknown> | null; hash: string | null; prevHash: string | null;
}
export interface AuditRelated { record: AuditRecord; related: AuditRecord[]; }
export interface AuditMeta { modules: string[]; actions: string[]; outcomes: string[]; sensitivities: string[]; }
export interface AuditFilter {
  from?: string; to?: string; module?: string; action?: string; outcome?: string; sensitivity?: string;
  actorUserId?: string; entityType?: string; entityId?: string; branchId?: string; correlationId?: string; q?: string;
  page?: number; size?: number;
}
export interface AuditCheckpoint {
  id: number; takenAt: string; lastSeq: number; lastHash: string; recordCount: number; kind: string;
  takenBy: string | null; signature: string;
}
export interface AuditVerifyResult {
  ok: boolean; checked: number; firstBrokenSeq: number | null; problems: string[]; checkpointsChecked: number; verifiedAt: string;
}

// ---- audit dashboard and alerts ----
export interface AuditDayCount { date: string; total: number; problems: number; }
export interface AuditNameCount { name: string; count: number; }
export interface AuditDashboard {
  from: string; to: string; days: number; total: number; failures: number; denied: number; actors: number; openAlerts: number;
  byDay: AuditDayCount[]; byModule: AuditNameCount[]; topActors: AuditNameCount[]; byOutcome: AuditNameCount[];
  recentProblems: AuditRecord[];
}
export type AuditSeverity = 'INFO' | 'WARNING' | 'CRITICAL';
export interface AuditAlert {
  id: number; createdAt: string; rule: string; severity: AuditSeverity; sensitivity: string; title: string;
  detail: string | null; actorUserId: string | null; actorName: string | null; branchId: string | null;
  firstSeq: number | null; lastSeq: number | null; occurrences: number; status: 'OPEN' | 'ACKNOWLEDGED';
  ackBy: string | null; ackAt: string | null; ackNote: string | null;
}

// ---- audit export, saved reports, archive, settings ----
export type AuditFormat = 'XLSX' | 'PDF' | 'CSV';
export interface AuditReportDef {
  id: number; name: string; frequency: 'DAILY' | 'WEEKLY' | 'MONTHLY'; format: AuditFormat; module: string | null;
  action: string | null; outcome: string | null; sensitivity: string | null; q: string | null; levels: string[];
  branchId: string | null; createdByName: string | null; createdAt: string; active: boolean; lastRunAt: string | null;
}
export interface AuditReportRequest {
  name: string; frequency: string; format: string; module?: string; action?: string; outcome?: string;
  sensitivity?: string; q?: string;
}
export interface AuditReportRun {
  id: number; defId: number; runAt: string; kind: 'SCHEDULED' | 'MANUAL'; periodFrom: string; periodTo: string;
  status: 'OK' | 'FAILED'; rowCount: number; truncated: boolean; fileName: string | null; sizeBytes: number; error: string | null;
}
export interface AuditSettings { archiveAfterMonths: number; nightlyVerify: boolean; lastArchiveAt: string | null; }
export interface AuditArchive {
  id: number; month: string; createdAt: string; createdBy: string | null; firstSeq: number; lastSeq: number; rowCount: number;
  firstPrevHash: string; lastHash: string; sha256: string; sizeBytes: number;
}
export interface AuditVerificationRun {
  id: number; runAt: string; kind: 'SCHEDULED' | 'MANUAL'; runBy: string | null; ok: boolean; checked: number;
  firstBrokenSeq: number | null; problems: string | null; durationMs: number;
}
