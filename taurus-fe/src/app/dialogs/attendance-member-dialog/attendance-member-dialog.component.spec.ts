import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ConfirmationService } from 'primeng/api';
import { DynamicDialogRef } from 'primeng/dynamicdialog';
import { Observable, of, throwError } from 'rxjs';
import { person } from '../../components/attendance-table/attendance-fixtures';
import { AttendanceFilters, AttendancePersonStatistics } from '../../module';
import { AttendanceStatisticsService } from '../../service';
import { AttendanceMemberDialogComponent } from './attendance-member-dialog.component';

describe('AttendanceMemberDialogComponent', () => {
    const filters: AttendanceFilters = { from: '2027-01-01', to: '2027-12-31', instrumentId: null, eventType: null };

    function render(result: Observable<AttendancePersonStatistics>) {
        const statisticsService = jasmine.createSpyObj<AttendanceStatisticsService>('AttendanceStatisticsService', ['getMember']);
        statisticsService.getMember.and.returnValue(result);
        const dialogRef = jasmine.createSpyObj<DynamicDialogRef>('DynamicDialogRef', ['close']);
        TestBed.configureTestingModule({
            imports: [AttendanceMemberDialogComponent],
            providers: [provideRouter([]), ConfirmationService, { provide: AttendanceStatisticsService, useValue: statisticsService }, { provide: DynamicDialogRef, useValue: dialogRef }]
        });
        const fixture = TestBed.createComponent(AttendanceMemberDialogComponent);
        for (const [name, value] of Object.entries({ userId: 1, name: 'Anna Rossi', filters })) fixture.componentRef.setInput(name, value);
        fixture.detectChanges();
        return { element: fixture.nativeElement as HTMLElement, statisticsService, dialogRef };
    }

    it('shows the events of the member in the period and closes when one is opened', () => {
        const { element, statisticsService, dialogRef } = render(of(person()));

        expect(statisticsService.getMember).toHaveBeenCalledOnceWith(1, filters, jasmine.anything());
        expect(element.querySelector('h2')?.textContent).toBe('Anna Rossi');
        expect(element.textContent).toContain('Eventi conclusi dal 01/01/2027 al 31/12/2027');
        const link = element.querySelector<HTMLAnchorElement>('tbody a')!;
        link.addEventListener('click', (event) => event.preventDefault());
        link.click();
        expect(dialogRef.close).toHaveBeenCalled();
    });

    it('closes when the detail cannot be read: the reason is in the toast', () => {
        expect(render(throwError(() => new Error('404'))).dialogRef.close).toHaveBeenCalled();
    });
});
