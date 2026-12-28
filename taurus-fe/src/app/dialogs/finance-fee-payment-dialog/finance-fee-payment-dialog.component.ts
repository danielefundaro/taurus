import { Component, inject, OnInit, ChangeDetectionStrategy } from '@angular/core';
import { DynamicDialogConfig, DynamicDialogRef } from 'primeng/dynamicdialog';
import { first } from 'rxjs';
import { ImportsModule } from '../../imports';
import { FinancialAccount, MembershipFeeCandidate, MembershipFeePlan, MembershipFeePosition } from '../../module';
import { MembershipFeesService, toIsoDate, withErrorSummary } from '../../service';

export type FeePaymentMode = 'register' | 'link';

export interface FeePaymentDialogData {
    mode: FeePaymentMode;
    plan: MembershipFeePlan;
    /** La posizione da cui parte il dialogo. */
    position: MembershipFeePosition;
    accounts: FinancialAccount[];
}

/** Una posizione del pagamento con l'importo che le si attribuisce. */
export interface FeeAllocationRow {
    positionId: number | null;
    amount: number | null;
}

/** Chiave di idempotenza: generata all'apertura e conservata fra i tentativi dello stesso dialogo. */
const newRequestKey = (): string => {
    if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') return crypto.randomUUID();
    const hex = Array.from({ length: 32 }, () => Math.floor(Math.random() * 16).toString(16));
    hex[12] = '4';
    hex[16] = ((parseInt(hex[16], 16) & 0x3) | 0x8).toString(16);
    const value = hex.join('');
    return `${value.slice(0, 8)}-${value.slice(8, 12)}-${value.slice(12, 16)}-${value.slice(16, 20)}-${value.slice(20)}`;
};

const round = (value: number): number => Math.round(value * 100) / 100;

const euro = (value: number): string => value.toLocaleString('it-IT', { style: 'currency', currency: 'EUR' });

/** Cifra d'esempio degli importi quando il piano non ha tariffe con un importo. */
const SAMPLE_AMOUNT = 10;

/**
 * Registra un'entrata ordinaria ripartita su una o più posizioni del piano, oppure collega alle posizioni un'entrata già
 * registrata. Il dialogo salva da sé: un errore lo lascia aperto con gli stessi dati e la stessa chiave del comando.
 */
@Component({
    selector: 'app-finance-fee-payment-dialog',
    standalone: true,
    imports: [ImportsModule],
    changeDetection: ChangeDetectionStrategy.Eager,
    templateUrl: './finance-fee-payment-dialog.component.html',
    styleUrl: './finance-fee-payment-dialog.component.scss'
})
export class FinanceFeePaymentDialogComponent implements OnInit {
    private readonly feesService = inject(MembershipFeesService);
    protected readonly mode: FeePaymentMode;
    protected readonly plan: MembershipFeePlan;
    protected readonly accounts: FinancialAccount[];
    protected readonly requestKey = newRequestKey();
    /** Segnaposto degli importi (filtro e posizioni): la prima tariffa del piano con un importo, altrimenti una cifra d'esempio. */
    protected readonly amountPlaceholder: string;
    protected positions: MembershipFeePosition[] = [];
    protected rows: FeeAllocationRow[];
    protected accountId?: number;
    protected bookingDate: Date = new Date();
    protected description = '';
    protected documentReference = '';
    protected saving = false;

    protected candidates: MembershipFeeCandidate[] = [];
    protected candidatesLoading = false;
    protected candidateFilters: { from: Date | null; to: Date | null; amount: number | null; text: string } = { from: null, to: null, amount: null, text: '' };
    protected movement?: MembershipFeeCandidate;

    constructor(
        private readonly dialogRef: DynamicDialogRef<FinanceFeePaymentDialogComponent>,
        private readonly config: DynamicDialogConfig<any, FeePaymentDialogData>
    ) {
        const data = this.config.inputValues!;
        this.mode = data.mode;
        this.plan = data.plan;
        const firstRate = [...(this.plan.rates ?? [])].sort((a, b) => a.displayOrder - b.displayOrder).find((rate) => rate.amount > 0);
        this.amountPlaceholder = euro(firstRate?.amount ?? SAMPLE_AMOUNT);
        this.accounts = (data.accounts ?? []).filter((account) => account.active !== false);
        if (this.accounts.length === 1) this.accountId = this.accounts[0].id;
        this.positions = [data.position];
        const remaining = data.position.remaining > 0 ? round(data.position.remaining) : null;
        this.rows = [{ positionId: data.position.id, amount: remaining }];
        this.candidateFilters.from = new Date(this.plan.year, 0, 1);
        this.candidateFilters.to = new Date();
        if (this.mode === 'link') this.candidateFilters.amount = remaining;
    }

    ngOnInit(): void {
        // Tutte le posizioni del piano: il pagamento di una famiglia ne copre più d'una.
        this.feesService
            .getPositions(this.plan.id, { size: 500 })
            .pipe(first())
            .subscribe((page) => (this.positions = page.items));
        if (this.mode === 'link') this.searchCandidates();
    }

    protected get heading(): string {
        return this.mode === 'register' ? 'Registra pagamento' : 'Collega movimento';
    }

    protected get subtitle(): string {
        return this.mode === 'register' ? `Un’entrata nella categoria «${this.plan.categoryName}», ripartita sulle posizioni.` : 'Un’entrata già registrata, ripartita sulle posizioni con la somma esatta.';
    }

    protected get total(): number {
        return round(this.rows.reduce((sum, row) => sum + (row.amount ?? 0), 0));
    }

    protected get descriptionPlaceholder(): string {
        const first = this.positionById(this.rows[0]?.positionId);
        return first ? `${this.plan.name} · ${first.userName}` : this.plan.name;
    }

    protected optionsFor(index: number): MembershipFeePosition[] {
        const chosen = new Set(this.rows.filter((_, position) => position !== index).map((row) => row.positionId));
        return this.positions.filter((position) => !chosen.has(position.id));
    }

    protected positionLabel(position: MembershipFeePosition): string {
        return `${position.userName} · residuo ${position.remaining.toLocaleString('it-IT', { style: 'currency', currency: 'EUR' })}`;
    }

    protected rowError(index: number): string | undefined {
        const row = this.rows[index];
        if (!row.positionId) return 'Scegli la posizione.';
        if (row.amount === null || row.amount <= 0) return 'Indica un importo maggiore di zero.';
        return undefined;
    }

    protected get sumError(): string | undefined {
        if (this.mode !== 'link' || !this.movement) return undefined;
        return this.total === round(this.movement.amount) ? undefined : `La somma deve essere uguale all’importo del movimento, ${this.movement.amount.toLocaleString('it-IT', { style: 'currency', currency: 'EUR' })}.`;
    }

    protected get invalidCount(): number {
        const rows = this.rows.filter((_, index) => this.rowError(index)).length;
        if (this.mode === 'register') return rows + (this.accountId ? 0 : 1) + (this.bookingDate ? 0 : 1);
        return rows + (this.movement ? 0 : 1) + (this.sumError ? 1 : 0);
    }

    protected addRow(): void {
        this.rows = [...this.rows, { positionId: null, amount: null }];
    }

    protected removeRow(index: number): void {
        if (this.rows.length === 1) return;
        this.rows = this.rows.filter((_, position) => position !== index);
    }

    protected onPositionChange(row: FeeAllocationRow, positionId: number | null): void {
        row.positionId = positionId;
        const position = this.positionById(positionId);
        if (position && row.amount === null && position.remaining > 0) row.amount = round(position.remaining);
    }

    protected searchCandidates(): void {
        this.candidatesLoading = true;
        this.feesService
            .getCandidates({
                from: this.candidateFilters.from ? toIsoDate(this.candidateFilters.from) : undefined,
                to: this.candidateFilters.to ? toIsoDate(this.candidateFilters.to) : undefined,
                amount: this.candidateFilters.amount,
                text: this.candidateFilters.text
            })
            .pipe(first())
            .subscribe({
                next: (candidates) => {
                    this.candidates = candidates;
                    if (this.movement && !candidates.some((candidate) => candidate.movementId === this.movement?.movementId)) this.movement = undefined;
                    this.candidatesLoading = false;
                },
                error: () => (this.candidatesLoading = false)
            });
    }

    protected chooseMovement(candidate: MembershipFeeCandidate): void {
        this.movement = candidate;
        // Con una sola posizione l'importo è quello del movimento.
        if (this.rows.length === 1) this.rows[0].amount = round(candidate.amount);
    }

    protected cancel(): void {
        this.dialogRef.close();
    }

    protected save(): void {
        if (this.invalidCount > 0 || this.saving) return;
        const allocations = this.rows.map((row) => ({ positionId: row.positionId!, amount: row.amount! }));
        this.saving = true;
        const request =
            this.mode === 'register'
                ? this.feesService.registerPayment(
                      {
                          requestKey: this.requestKey,
                          accountId: this.accountId!,
                          bookingDate: toIsoDate(this.bookingDate),
                          description: this.description.trim() || null,
                          documentReference: this.documentReference.trim() || null,
                          allocations
                      },
                      withErrorSummary('Pagamento non registrato')
                  )
                : this.feesService.linkMovement({ movementId: this.movement!.movementId, allocations }, withErrorSummary('Movimento non collegato'));
        request.pipe(first()).subscribe({
            next: (payment) => {
                this.saving = false;
                this.dialogRef.close(payment);
            },
            error: () => (this.saving = false)
        });
    }

    private positionById(id: number | null | undefined): MembershipFeePosition | undefined {
        return this.positions.find((position) => position.id === id);
    }
}
