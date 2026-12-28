import { Component, ChangeDetectionStrategy } from '@angular/core';
import { DynamicDialogConfig, DynamicDialogRef } from 'primeng/dynamicdialog';
import { ImportsModule } from '../../imports';
import { MembershipFeePosition, MembershipFeePositionUpdate, MembershipFeeRate } from '../../module';

export interface FeePositionDialogData {
    position: MembershipFeePosition;
    rates: MembershipFeeRate[];
}

/** Tariffa, importo corretto a mano, esenzione e note di una posizione. */
@Component({
    selector: 'app-finance-fee-position-dialog',
    standalone: true,
    imports: [ImportsModule],
    changeDetection: ChangeDetectionStrategy.Eager,
    templateUrl: './finance-fee-position-dialog.component.html'
})
export class FinanceFeePositionDialogComponent {
    protected readonly position: MembershipFeePosition;
    protected readonly rates: MembershipFeeRate[];
    protected rateId: number;
    /** Vuoto: la posizione deve l'importo della tariffa. */
    protected amountDue: number | null;
    protected exempt: boolean;
    protected notes: string;

    constructor(
        private readonly dialogRef: DynamicDialogRef<FinanceFeePositionDialogComponent>,
        private readonly config: DynamicDialogConfig<any, FeePositionDialogData>
    ) {
        const data = this.config.inputValues!;
        this.position = data.position;
        this.rates = data.rates;
        this.rateId = data.position.rateId;
        this.amountDue = data.position.amountOverridden ? data.position.amountDue : null;
        this.exempt = data.position.exempt;
        this.notes = data.position.notes ?? '';
    }

    protected get rateAmount(): number {
        return this.rates.find((rate) => rate.id === this.rateId)?.amount ?? 0;
    }

    protected get amountError(): string | undefined {
        return this.amountDue !== null && this.amountDue < 0 ? 'L’importo non può essere negativo.' : undefined;
    }

    protected get invalidCount(): number {
        return (this.amountError ? 1 : 0) + (this.rateId ? 0 : 1);
    }

    protected cancel(): void {
        this.dialogRef.close();
    }

    protected save(): void {
        if (this.invalidCount > 0) return;
        const result: MembershipFeePositionUpdate = {
            rateId: this.rateId,
            amountDue: this.amountDue,
            exempt: this.exempt,
            notes: this.notes.trim() || null,
            version: this.position.version
        };
        this.dialogRef.close(result);
    }
}
