import { Component, EventEmitter, Input, OnInit, Output, ChangeDetectionStrategy } from '@angular/core';
import { DialogService } from 'primeng/dynamicdialog';
import { first } from 'rxjs';
import { FeePaymentDialogData, FeePaymentMode, FinanceFeePaymentDialogComponent } from '../../dialogs/finance-fee-payment-dialog/finance-fee-payment-dialog.component';
import { FeePlanDialogData, FinanceFeePlanDialogComponent } from '../../dialogs/finance-fee-plan-dialog/finance-fee-plan-dialog.component';
import { FeePositionDialogData, FinanceFeePositionDialogComponent } from '../../dialogs/finance-fee-position-dialog/finance-fee-position-dialog.component';
import { ImportsModule } from '../../imports';
import {
    FinancialAccount,
    FinancialCategory,
    MEMBERSHIP_FEE_STATUS_LABELS,
    MembershipFeeMemberOption,
    MembershipFeePayment,
    MembershipFeePlan,
    MembershipFeePlanRequest,
    MembershipFeePosition,
    MembershipFeePositionUpdate,
    MembershipFeeStatus
} from '../../module';
import { ConfirmService, MembershipFeesService, ToastService, withErrorSummary } from '../../service';

/** Il filtro aperto dal link della dashboard: le posizioni scadute. */
export type MembershipFeesAttention = 'overdue';

const currency = new Intl.NumberFormat('it-IT', { style: 'currency', currency: 'EUR' });

/**
 * La scheda Quote della gestione economica (docs/membership-fees-spec.md): un piano per esercizio con le tariffe, le
 * posizioni dei soci con lo stato calcolato dal backend, i pagamenti registrati o collegati e i promemoria.
 */
@Component({
    selector: 'app-finance-membership-fees',
    standalone: true,
    imports: [ImportsModule],
    templateUrl: './finance-membership-fees.component.html',
    styleUrl: './finance-membership-fees.component.scss',
    changeDetection: ChangeDetectionStrategy.Eager,
    providers: [DialogService]
})
export class FinanceMembershipFeesComponent implements OnInit {
    @Input() accounts: FinancialAccount[] = [];
    @Input() categories: FinancialCategory[] = [];
    @Input() initialAttention?: MembershipFeesAttention;
    /** Un pagamento crea o collega un movimento: saldi e movimenti della pagina cambiano. */
    @Output() readonly changed = new EventEmitter<void>();

    protected plans: MembershipFeePlan[] = [];
    protected plan?: MembershipFeePlan;
    protected plansLoading = false;
    protected positions: MembershipFeePosition[] = [];
    protected totalPositions = 0;
    protected positionsLoading = false;
    protected selection: MembershipFeePosition[] = [];
    protected filters: { status: MembershipFeeStatus | null; overdue: boolean | null; rateId: number | null; text: string } = { status: null, overdue: null, rateId: null, text: '' };
    protected busy = false;

    protected members: MembershipFeeMemberOption[] = [];
    protected memberId: number | null = null;
    protected addingMember = false;
    protected applyRateId: number | null = null;

    protected readonly statusOptions = (Object.keys(MEMBERSHIP_FEE_STATUS_LABELS) as MembershipFeeStatus[]).map((value) => ({ value, label: MEMBERSHIP_FEE_STATUS_LABELS[value].label }));
    protected readonly overdueOptions = [
        { label: 'Tutte', value: null },
        { label: 'Scadute', value: true }
    ];

    constructor(
        private readonly feesService: MembershipFeesService,
        private readonly dialogService: DialogService,
        private readonly confirmService: ConfirmService,
        private readonly toastService: ToastService
    ) {}

    ngOnInit(): void {
        if (this.initialAttention === 'overdue') this.filters.overdue = true;
        this.loadPlans();
    }

    protected get yearOptions(): { label: string; value: number }[] {
        return this.plans.map((plan) => ({ label: String(plan.year), value: plan.id }));
    }

    protected statusLabel(status: MembershipFeeStatus): { label: string; severity: 'success' | 'info' | 'warn' | 'danger' | 'secondary' } {
        return MEMBERSHIP_FEE_STATUS_LABELS[status];
    }

    protected memberLabel(member: MembershipFeeMemberOption): string {
        const notes = [member.external ? 'esterno' : null, member.active ? null : 'non attivo'].filter(Boolean);
        return notes.length ? `${member.name} (${notes.join(', ')})` : member.name;
    }

    // ---- Piani ----

    protected loadPlans(selectId?: number): void {
        this.plansLoading = true;
        this.feesService
            .getPlans()
            .pipe(first())
            .subscribe({
                next: (plans) => {
                    this.plans = plans;
                    this.plansLoading = false;
                    this.selectPlan(this.planToOpen(plans, selectId ?? this.plan?.id)?.id);
                },
                error: () => (this.plansLoading = false)
            });
    }

    /**
     * Rilegge piani e posizioni restando su piano, filtri e selezione correnti. La pagina la chiama quando si torna
     * sulla scheda: eliminare o modificare un movimento nella scheda Movimenti libera o cambia i pagamenti.
     */
    refresh(): void {
        this.feesService
            .getPlans()
            .pipe(first())
            .subscribe((plans) => {
                this.plans = plans;
                const current = plans.find((plan) => plan.id === this.plan?.id);
                if (!current) {
                    this.selectPlan(this.planToOpen(plans)?.id);
                    return;
                }
                this.plan = current;
                this.loadPositions();
            });
    }

    /** Il piano richiesto, se c'è, altrimenti quello dell'anno in corso o il primo. */
    private planToOpen(plans: MembershipFeePlan[], planId?: number): MembershipFeePlan | undefined {
        const currentYear = new Date().getFullYear();
        return plans.find((plan) => plan.id === planId) ?? plans.find((plan) => plan.year === currentYear) ?? plans[0];
    }

    protected selectPlan(planId?: number): void {
        this.plan = this.plans.find((plan) => plan.id === planId);
        this.selection = [];
        this.members = [];
        this.memberId = null;
        this.applyRateId = null;
        if (this.plan) this.loadPositions();
        else {
            this.positions = [];
            this.totalPositions = 0;
        }
    }

    protected openPlan(plan?: MembershipFeePlan): void {
        const nextYear = this.plans.length ? Math.max(...this.plans.map((item) => item.year)) + 1 : new Date().getFullYear();
        const ref = this.dialogService.open(FinanceFeePlanDialogComponent, {
            inputValues: { plan, year: nextYear, categories: this.categories } satisfies FeePlanDialogData,
            closable: false,
            modal: true,
            showHeader: false,
            width: '40rem',
            breakpoints: { '960px': '75vw', '640px': '94vw' }
        });
        ref?.onClose.pipe(first()).subscribe((request?: MembershipFeePlanRequest) => {
            if (request) this.savePlan(plan, request);
        });
    }

    private savePlan(plan: MembershipFeePlan | undefined, request: MembershipFeePlanRequest): void {
        this.busy = true;
        const save = plan ? this.feesService.updatePlan(plan.id, request, withErrorSummary('Piano non salvato')) : this.feesService.createPlan(request, withErrorSummary('Piano non creato'));
        save.pipe(first()).subscribe({
            next: (saved) => {
                this.busy = false;
                this.toastService.success(plan ? 'Piano aggiornato' : 'Piano creato', plan ? `«${saved.name}» è stato aggiornato.` : `Ora puoi generare le posizioni di «${saved.name}».`);
                this.loadPlans(saved.id);
            },
            error: () => {
                this.busy = false;
                if (plan) this.loadPlans(plan.id);
            }
        });
    }

    protected deletePlan(): void {
        const plan = this.plan;
        if (!plan) return;
        this.confirmService.confirmDestructive({
            title: `Eliminare «${plan.name}»?`,
            consequence: 'Si eliminano anche le posizioni e le tariffe. Non è possibile se qualche posizione ha pagamenti.',
            actionLabel: 'Elimina piano',
            accept: () =>
                this.feesService
                    .deletePlan(plan.id, withErrorSummary('Piano non eliminato'))
                    .pipe(first())
                    .subscribe(() => {
                        this.toastService.success('Piano eliminato', `«${plan.name}» è stato eliminato.`);
                        this.plan = undefined;
                        this.loadPlans();
                    })
        });
    }

    protected generatePositions(): void {
        const plan = this.plan;
        if (!plan) return;
        this.busy = true;
        this.feesService
            .generatePositions(plan.id, withErrorSummary('Posizioni non generate'))
            .pipe(first())
            .subscribe({
                next: ({ created }) => {
                    this.busy = false;
                    this.toastService.success('Posizioni generate', created === 0 ? 'Tutti i soci hanno già una posizione.' : created === 1 ? 'È stata creata 1 posizione.' : `Sono state create ${created} posizioni.`);
                    this.loadPlans(plan.id);
                },
                error: () => (this.busy = false)
            });
    }

    // ---- Posizioni ----

    protected loadPositions(): void {
        const plan = this.plan;
        if (!plan) return;
        this.positionsLoading = true;
        this.feesService
            .getPositions(plan.id, { ...this.filters, size: 500 })
            .pipe(first())
            .subscribe({
                next: (page) => {
                    this.positions = page.items;
                    this.totalPositions = page.totalItems;
                    const ids = new Set(page.items.map((position) => position.id));
                    this.selection = this.selection.filter((position) => ids.has(position.id));
                    this.positionsLoading = false;
                },
                error: () => (this.positionsLoading = false)
            });
    }

    protected clearFilters(): void {
        this.filters = { status: null, overdue: null, rateId: null, text: '' };
        this.loadPositions();
    }

    protected get hasFilters(): boolean {
        return !!(this.filters.status || this.filters.overdue || this.filters.rateId || this.filters.text.trim());
    }

    protected loadMembers(): void {
        if (!this.plan || this.members.length) return;
        this.feesService
            .getAvailableMembers(this.plan.id)
            .pipe(first())
            .subscribe((members) => (this.members = members));
    }

    protected addMember(): void {
        const plan = this.plan;
        if (!plan || !this.memberId) return;
        this.addingMember = true;
        this.feesService
            .addPosition(plan.id, this.memberId, null, withErrorSummary('Posizione non aggiunta'))
            .pipe(first())
            .subscribe({
                next: (position) => {
                    this.addingMember = false;
                    this.memberId = null;
                    this.members = this.members.filter((member) => member.id !== position.userId);
                    this.toastService.success('Posizione aggiunta', `${position.userName} ha ora una posizione nel piano.`);
                    this.loadPlans(plan.id);
                },
                error: () => (this.addingMember = false)
            });
    }

    protected editPosition(position: MembershipFeePosition): void {
        const plan = this.plan;
        if (!plan) return;
        const ref = this.dialogService.open(FinanceFeePositionDialogComponent, {
            inputValues: { position, rates: plan.rates } satisfies FeePositionDialogData,
            closable: false,
            modal: true,
            showHeader: false,
            width: '34rem',
            breakpoints: { '960px': '75vw', '640px': '94vw' }
        });
        ref?.onClose.pipe(first()).subscribe((update?: MembershipFeePositionUpdate) => {
            if (!update) return;
            this.feesService
                .updatePosition(position.id, update, withErrorSummary('Posizione non salvata'))
                .pipe(first())
                .subscribe({
                    next: (saved) => {
                        this.toastService.success('Posizione aggiornata', `La posizione di ${saved.userName} è stata aggiornata.`);
                        this.loadPlans(plan.id);
                    },
                    error: () => this.loadPositions()
                });
        });
    }

    protected deletePosition(position: MembershipFeePosition): void {
        const plan = this.plan;
        if (!plan) return;
        this.confirmService.confirmDestructive({
            title: `Eliminare la posizione di ${position.userName}?`,
            consequence: 'La posizione esce dal piano. Si può aggiungere di nuovo.',
            actionLabel: 'Elimina posizione',
            accept: () =>
                this.feesService
                    .deletePosition(position.id, withErrorSummary('Posizione non eliminata'))
                    .pipe(first())
                    .subscribe(() => {
                        this.members = [];
                        this.toastService.success('Posizione eliminata', `La posizione di ${position.userName} è stata eliminata.`);
                        this.loadPlans(plan.id);
                    })
        });
    }

    protected applyRate(): void {
        const plan = this.plan;
        const rate = plan?.rates.find((item) => item.id === this.applyRateId);
        if (!plan || !rate || !this.selection.length) return;
        const count = this.selection.length;
        this.confirmService.confirmReversible({
            title: `Applicare la tariffa «${rate.name}»?`,
            consequence: `${count === 1 ? 'La posizione scelta deve' : `Le ${count} posizioni scelte devono`} ${currency.format(rate.amount)}; le correzioni manuali dell'importo si perdono.`,
            actionLabel: 'Applica tariffa',
            accept: () =>
                this.feesService
                    .applyRate(
                        plan.id,
                        rate.id,
                        this.selection.map((position) => position.id),
                        withErrorSummary('Tariffa non applicata')
                    )
                    .pipe(first())
                    .subscribe(({ updated }) => {
                        this.toastService.success('Tariffa applicata', updated === 1 ? 'Aggiornata 1 posizione.' : `Aggiornate ${updated} posizioni.`);
                        this.selection = [];
                        this.applyRateId = null;
                        this.loadPlans(plan.id);
                    })
        });
    }

    protected exportPositions(format: 'csv' | 'xlsx'): void {
        const plan = this.plan;
        if (!plan) return;
        this.feesService
            .exportPositions(plan.id, format, withErrorSummary('Esportazione non riuscita'))
            .pipe(first())
            .subscribe((blob) => {
                const url = URL.createObjectURL(blob);
                const anchor = document.createElement('a');
                anchor.href = url;
                anchor.download = `quote-${plan.year}.${format}`;
                anchor.click();
                URL.revokeObjectURL(url);
            });
    }

    protected sendReminders(): void {
        const plan = this.plan;
        if (!plan) return;
        const chosen = this.selection.map((position) => position.id);
        this.confirmService.confirmReversible({
            title: 'Inviare i promemoria?',
            consequence: chosen.length
                ? 'Il promemoria arriva ai soci scelti con la quota da versare o parziale. Lo stesso giorno non si ripete.'
                : 'Il promemoria arriva a tutti i soci con la quota da versare o parziale. Lo stesso giorno non si ripete.',
            actionLabel: 'Invia promemoria',
            accept: () =>
                this.feesService
                    .sendReminders(plan.id, chosen, withErrorSummary('Promemoria non inviati'))
                    .pipe(first())
                    .subscribe(({ sent }) => this.toastService.success('Promemoria', sent === 0 ? 'Nessun promemoria da inviare oggi.' : sent === 1 ? 'Promemoria inviato a 1 socio.' : `Promemoria inviato a ${sent} soci.`))
        });
    }

    // ---- Pagamenti ----

    protected openPayment(position: MembershipFeePosition, mode: FeePaymentMode): void {
        const plan = this.plan;
        if (!plan) return;
        const ref = this.dialogService.open(FinanceFeePaymentDialogComponent, {
            inputValues: { mode, plan, position, accounts: this.accounts } satisfies FeePaymentDialogData,
            closable: false,
            modal: true,
            showHeader: false,
            width: mode === 'link' ? '52rem' : '42rem',
            breakpoints: { '960px': '85vw', '640px': '96vw' }
        });
        ref?.onClose.pipe(first()).subscribe((payment?: MembershipFeePayment) => {
            if (!payment) return;
            const count = payment.allocations.length;
            this.toastService.success(mode === 'register' ? 'Pagamento registrato' : 'Movimento collegato', `${currency.format(payment.amount)} per ${count === 1 ? '1 posizione' : `${count} posizioni`}.`);
            this.loadPlans(plan.id);
            this.changed.emit();
        });
    }
}
