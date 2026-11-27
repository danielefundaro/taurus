import { ChangeDetectionStrategy, Component, OnInit } from '@angular/core';
import { first } from 'rxjs';
import { ImportsModule } from '../../imports';
import { MEMBERSHIP_FEE_STATUS_LABELS, OwnMembershipFee } from '../../module';
import { MembershipFeesService, withSilentErrors } from '../../service';

/**
 * «Le mie quote» del profilo (docs/membership-fees-spec.md): le posizioni del socio per esercizio, con stato, scadenza e
 * date dei pagamenti, senza conti né note. Senza posizioni il riquadro non compare.
 */
@Component({
    selector: 'app-own-membership-fees',
    standalone: true,
    imports: [ImportsModule],
    templateUrl: './own-membership-fees.component.html',
    changeDetection: ChangeDetectionStrategy.Eager
})
export class OwnMembershipFeesComponent implements OnInit {
    protected fees: OwnMembershipFee[] = [];
    protected readonly statusLabels = MEMBERSHIP_FEE_STATUS_LABELS;

    constructor(private readonly feesService: MembershipFeesService) {}

    ngOnInit(): void {
        this.feesService
            .getOwn(withSilentErrors())
            .pipe(first())
            .subscribe({ next: (fees) => (this.fees = fees), error: () => (this.fees = []) });
    }

    protected status(fee: OwnMembershipFee): { label: string; severity: 'success' | 'info' | 'warn' | 'danger' | 'secondary' } {
        return this.statusLabels[fee.status];
    }

    protected paymentDates(fee: OwnMembershipFee): string {
        return fee.paymentDates.map((date) => new Date(`${date}T00:00:00`).toLocaleDateString('it-IT', { day: '2-digit', month: '2-digit', year: 'numeric' })).join(', ');
    }
}
