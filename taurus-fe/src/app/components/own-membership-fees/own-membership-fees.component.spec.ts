import { registerLocaleData } from '@angular/common';
import localeIt from '@angular/common/locales/it';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { OwnMembershipFee } from '../../module';
import { MembershipFeesService } from '../../service';
import { OwnMembershipFeesComponent } from './own-membership-fees.component';

describe('OwnMembershipFeesComponent', () => {
    beforeAll(() => registerLocaleData(localeIt, 'it-IT'));

    const fee: OwnMembershipFee = {
        planId: 7,
        year: 2026,
        planName: 'Quota associativa 2026',
        dueDate: '2026-03-31',
        rateName: 'Ordinaria',
        due: 30,
        paid: 10,
        remaining: 20,
        status: 'PARTIALLY_PAID',
        overdue: true,
        paymentDates: ['2026-02-03', '2026-04-10']
    };

    function render(result: ReturnType<MembershipFeesService['getOwn']>): HTMLElement {
        const feesService = jasmine.createSpyObj<MembershipFeesService>('MembershipFeesService', ['getOwn']);
        feesService.getOwn.and.returnValue(result);
        TestBed.configureTestingModule({ imports: [OwnMembershipFeesComponent], providers: [{ provide: MembershipFeesService, useValue: feesService }] });
        const fixture = TestBed.createComponent(OwnMembershipFeesComponent);
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    }

    it('lists the positions of the member with state, overdue mark and payment dates', () => {
        const element = render(of([fee]));

        expect(element.textContent).toContain('Le mie quote');
        expect(element.textContent).toContain('Quota associativa 2026');
        expect(element.textContent).toContain('Parziale');
        expect(element.textContent).toContain('Scaduta');
        expect(element.textContent).toContain('03/02/2026, 10/04/2026');
    });

    it('shows nothing without positions', () => {
        expect(render(of([])).textContent?.trim()).toBe('');
    });

    it('stays hidden when the request fails', () => {
        expect(render(throwError(() => new Error('403'))).textContent?.trim()).toBe('');
    });
});
