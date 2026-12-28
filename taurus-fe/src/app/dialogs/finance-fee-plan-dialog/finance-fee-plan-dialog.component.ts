import { Component, ChangeDetectionStrategy } from '@angular/core';
import { DynamicDialogConfig, DynamicDialogRef } from 'primeng/dynamicdialog';
import { RadioButtonModule } from 'primeng/radiobutton';
import { ImportsModule } from '../../imports';
import { FinancialCategory, MembershipFeePlan, MembershipFeePlanRequest } from '../../module';
import { toIsoDate } from '../../service';

export interface FeePlanDialogData {
    plan?: MembershipFeePlan;
    /** Esercizio proposto per un nuovo piano. */
    year?: number;
    categories: FinancialCategory[];
}

/** Una tariffa nel modulo: `id` assente per una tariffa nuova. */
export interface FeeRateDraft {
    id?: number;
    name: string;
    amount: number | null;
    inUse: boolean;
}

const PROPOSED_CATEGORY = 'quote associative';

/** Piano annuale delle quote: esercizio, scadenza, categoria d'entrata e tariffe, una delle quali predefinita. */
@Component({
    selector: 'app-finance-fee-plan-dialog',
    standalone: true,
    imports: [ImportsModule, RadioButtonModule],
    changeDetection: ChangeDetectionStrategy.Eager,
    templateUrl: './finance-fee-plan-dialog.component.html',
    styleUrl: './finance-fee-plan-dialog.component.scss'
})
export class FinanceFeePlanDialogComponent {
    protected readonly editing: boolean;
    protected readonly categories: FinancialCategory[];
    protected year: number | null;
    protected name: string;
    protected description: string;
    protected dueDate: Date | null;
    protected categoryId?: number;
    protected rates: FeeRateDraft[];
    protected defaultIndex = 0;
    private readonly version?: number;

    constructor(
        private readonly dialogRef: DynamicDialogRef<FinanceFeePlanDialogComponent>,
        private readonly config: DynamicDialogConfig<any, FeePlanDialogData>
    ) {
        const data = this.config.inputValues;
        const plan = data?.plan;
        this.editing = !!plan;
        // Solo le categorie attive che ammettono le entrate, più quella già scelta dal piano.
        this.categories = (data?.categories ?? []).filter((category) => (category.active !== false && category.direction !== 'EXPENSE') || category.id === plan?.categoryId);
        if (plan) {
            this.year = plan.year;
            this.name = plan.name;
            this.description = plan.description ?? '';
            this.dueDate = new Date(`${plan.dueDate}T00:00:00`);
            this.categoryId = plan.categoryId;
            this.rates = plan.rates.map((rate) => ({ id: rate.id, name: rate.name, amount: rate.amount, inUse: rate.inUse }));
            this.defaultIndex = Math.max(
                0,
                plan.rates.findIndex((rate) => rate.defaultRate)
            );
            this.version = plan.version;
        } else {
            this.year = data?.year ?? new Date().getFullYear();
            this.name = `Quota associativa ${this.year}`;
            this.description = '';
            this.dueDate = new Date(this.year, 2, 31);
            this.categoryId = this.categories.find((category) => category.name.trim().toLowerCase() === PROPOSED_CATEGORY)?.id;
            this.rates = [{ name: 'Ordinaria', amount: null, inUse: false }];
        }
    }

    protected get yearError(): string | undefined {
        return this.year && this.year >= 1900 && this.year <= 9999 ? undefined : 'Indica l’esercizio.';
    }

    protected get nameError(): string | undefined {
        return this.name.trim() ? undefined : 'Indica il nome del piano.';
    }

    protected get dueDateError(): string | undefined {
        return this.dueDate ? undefined : 'Indica la scadenza.';
    }

    protected get categoryError(): string | undefined {
        return this.categoryId ? undefined : 'Scegli la categoria d’entrata.';
    }

    protected rateError(index: number): string | undefined {
        const rate = this.rates[index];
        if (!rate.name.trim()) return 'Indica il nome.';
        if (rate.amount === null || rate.amount === undefined || rate.amount < 0) return 'Indica un importo, anche zero.';
        const name = rate.name.trim().toLowerCase();
        if (this.rates.findIndex((other) => other.name.trim().toLowerCase() === name) !== index) return 'Nome già usato.';
        return undefined;
    }

    protected get invalidCount(): number {
        const fields = [this.yearError, this.nameError, this.dueDateError, this.categoryError].filter(Boolean).length;
        return fields + this.rates.filter((_, index) => this.rateError(index)).length + (this.rates.length ? 0 : 1);
    }

    protected onYearChange(year: number | null): void {
        // Il nome e la scadenza proposti seguono l'esercizio finché non sono stati cambiati.
        if (!this.editing && this.year && this.name === `Quota associativa ${this.year}`) this.name = year ? `Quota associativa ${year}` : '';
        if (!this.editing && year && this.dueDate && this.year && this.dueDate.getFullYear() === this.year) this.dueDate = new Date(year, this.dueDate.getMonth(), this.dueDate.getDate());
        this.year = year;
    }

    protected addRate(): void {
        this.rates = [...this.rates, { name: '', amount: null, inUse: false }];
    }

    protected removeRate(index: number): void {
        if (this.rates[index].inUse || this.rates.length === 1) return;
        this.rates = this.rates.filter((_, position) => position !== index);
        if (this.defaultIndex === index) this.defaultIndex = 0;
        else if (this.defaultIndex > index) this.defaultIndex--;
    }

    protected cancel(): void {
        this.dialogRef.close();
    }

    protected save(): void {
        if (this.invalidCount > 0 || !this.year || !this.dueDate || !this.categoryId) return;
        const request: MembershipFeePlanRequest = {
            year: this.year,
            name: this.name.trim(),
            description: this.description.trim() || null,
            dueDate: toIsoDate(this.dueDate),
            categoryId: this.categoryId,
            rates: this.rates.map((rate, index) => ({ id: rate.id ?? null, name: rate.name.trim(), amount: rate.amount ?? 0, defaultRate: index === this.defaultIndex })),
            version: this.version ?? null
        };
        this.dialogRef.close(request);
    }
}
