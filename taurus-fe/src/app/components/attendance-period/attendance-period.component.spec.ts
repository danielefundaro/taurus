import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AttendancePeriod } from '../../module';
import { attendancePeriod, AttendancePeriodComponent } from './attendance-period.component';

describe('attendancePeriod', () => {
    it('proposes periods that end today, both ends included, and the current calendar year', () => {
        const today = new Date(2027, 4, 15);
        expect(attendancePeriod('QUARTER', today)).toEqual({ from: '2027-02-16', to: '2027-05-15' });
        expect(attendancePeriod('YEAR', today)).toEqual({ from: '2026-05-16', to: '2027-05-15' });
        expect(attendancePeriod('CALENDAR_YEAR', today)).toEqual({ from: '2027-01-01', to: '2027-12-31' });
    });

    it('does not skip a month that is shorter than the current one', () => {
        expect(attendancePeriod('QUARTER', new Date(2027, 4, 31))).toEqual({ from: '2027-03-01', to: '2027-05-31' });
        expect(attendancePeriod('YEAR', new Date(2028, 1, 29))).toEqual({ from: '2027-03-01', to: '2028-02-29' });
        expect(attendancePeriod('QUARTER', new Date(2027, 4, 30))).toEqual({ from: '2027-03-01', to: '2027-05-30' });
    });

    it('never proposes more than twelve months, whatever the day, as the backend counts them', () => {
        for (let day = new Date(2027, 0, 1); day.getFullYear() < 2032; day = new Date(day.getFullYear(), day.getMonth(), day.getDate() + 1)) {
            const { from, to } = attendancePeriod('YEAR', day);
            const [year, month, date] = from.split('-').map(Number);
            // Come LocalDate.plusMonths: un giorno che manca diventa l'ultimo del mese.
            const limit = new Date(year + 1, month - 1, Math.min(date, new Date(year + 1, month, 0).getDate()));
            const [toYear, toMonth, toDate] = to.split('-').map(Number);
            expect(new Date(toYear, toMonth - 1, toDate) < limit)
                .withContext(`${from} - ${to}`)
                .toBeTrue();
        }
    });
});

describe('AttendancePeriodComponent', () => {
    let fixture: ComponentFixture<AttendancePeriodComponent>;
    let component: AttendancePeriodComponent;
    let emitted: AttendancePeriod[];

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [AttendancePeriodComponent] });
        fixture = TestBed.createComponent(AttendancePeriodComponent);
        component = fixture.componentInstance;
        emitted = [];
        component.periodChange.subscribe((period) => emitted.push(period));
        fixture.componentRef.setInput('period', attendancePeriod('YEAR'));
        fixture.detectChanges();
    });

    it('recognizes the shortcut of the period and changes it', () => {
        expect(component['selected']).toBe('YEAR');
        const buttons = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('p-togglebutton, p-toggle-button'));
        expect(buttons.map((button) => button.textContent?.trim())).toEqual(['Ultimi 3 mesi', 'Ultimi 12 mesi', 'Anno solare']);

        component['choose']('QUARTER');
        expect(emitted).toEqual([attendancePeriod('QUARTER')]);

        fixture.componentRef.setInput('period', { from: '2026-02-01', to: '2026-02-10' });
        expect(component['selected']).toBeNull();
    });

    it('asks for a period only when the dates make one', () => {
        component['from'] = new Date(2027, 0, 10);
        component['to'] = new Date(2027, 0, 1);
        component['changeDates']();
        fixture.changeDetectorRef.markForCheck();
        fixture.detectChanges();
        expect(emitted).toEqual([]);
        expect((fixture.nativeElement as HTMLElement).querySelector('[role=alert]')?.textContent).toContain('La data di inizio deve precedere quella di fine.');

        component['to'] = null;
        component['changeDates']();
        expect(component['problem']).toBe('Indica una data di inizio e una di fine.');
        expect(emitted).toEqual([]);

        component['to'] = new Date(2027, 0, 31);
        component['changeDates']();
        expect(emitted).toEqual([{ from: '2027-01-10', to: '2027-01-31' }]);
    });
});
