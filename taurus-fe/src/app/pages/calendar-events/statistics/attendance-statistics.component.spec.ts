import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { DialogService } from 'primeng/dynamicdialog';
import { of, Subject, throwError } from 'rxjs';
import { attendancePeriod } from '../../../components/attendance-period/attendance-period.component';
import { ANNA, BRUNO, indicators, overview, readable } from '../../../components/attendance-table/attendance-fixtures';
import { AttendanceMemberDialogComponent } from '../../../dialogs/attendance-member-dialog/attendance-member-dialog.component';
import { AttendanceOverview, EnsembleInstrument } from '../../../module';
import { AttendanceStatisticsService, InstrumentsService } from '../../../service';
import { AttendanceStatisticsComponent } from './attendance-statistics.component';

describe('AttendanceStatisticsComponent', () => {
    let statisticsService: jasmine.SpyObj<AttendanceStatisticsService>;
    let instrumentsService: jasmine.SpyObj<InstrumentsService>;
    let dialogService: jasmine.SpyObj<DialogService>;
    let fixture: ComponentFixture<AttendanceStatisticsComponent>;
    let component: AttendanceStatisticsComponent;

    beforeEach(() => {
        statisticsService = jasmine.createSpyObj<AttendanceStatisticsService>('AttendanceStatisticsService', ['getOverview', 'getUncoveredEvents', 'export']);
        statisticsService.getOverview.and.returnValue(of(overview()));
        instrumentsService = jasmine.createSpyObj<InstrumentsService>('InstrumentsService', ['ensembleReference']);
        instrumentsService.ensembleReference.and.returnValue(of([{ id: 3, name: 'Tromba' } as EnsembleInstrument]));
        dialogService = jasmine.createSpyObj<DialogService>('DialogService', ['open']);
        TestBed.configureTestingModule({
            imports: [AttendanceStatisticsComponent],
            providers: [provideRouter([]), { provide: AttendanceStatisticsService, useValue: statisticsService }, { provide: InstrumentsService, useValue: instrumentsService }]
        }).overrideComponent(AttendanceStatisticsComponent, { set: { providers: [{ provide: DialogService, useValue: dialogService }] } });
        fixture = TestBed.createComponent(AttendanceStatisticsComponent);
        component = fixture.componentInstance;
    });

    function render(): HTMLElement {
        fixture.changeDetectorRef.markForCheck();
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    }

    const text = () => readable(render());
    const tabs = () => Array.from(render().querySelectorAll('p-tab')).map((tab) => tab.textContent?.trim());
    const lastQuery = () => statisticsService.getOverview.calls.mostRecent().args;

    it('opens on the members of the last year with purpose, limits, coverage and totals', () => {
        const shown = text();

        expect(lastQuery().slice(0, 3)).toEqual([{ ...attendancePeriod('YEAR'), instrumentId: null, eventType: null }, 'MEMBER', { page: 0, size: 25, sort: 'name,asc' }]);
        expect(shown).toContain("Le statistiche aiutano a organizzare l'attività e l'organico. Si basano soltanto su disponibilità e presenze registrate e possono essere incomplete.");
        expect(shown).toContain('Valgono i ruoli di oggi anche per gli eventi passati.');
        expect(shown).toContain('12 eventi su 40 non hanno presenze registrate: sono esclusi dai tassi di presenza.');
        expect(shown).toContain('Risposte date 7 su 11 attese');
        expect(shown).toContain('Anna Rossi');
        expect(tabs()).toEqual(['Soci', 'Strumenti', 'Tipi di evento']);
        expect(render().querySelector('app-attendance-chart canvas')).not.toBeNull();
    });

    it('hides the kinds of event without the preparation', () => {
        statisticsService.getOverview.and.returnValue(of(overview({ eventTypesAvailable: false })));
        expect(tabs()).toEqual(['Soci', 'Strumenti']);
        expect(render().querySelectorAll('.statistics-filters__selects p-select').length).toBe(1);
    });

    it('changes the tab from the first page and never shows the rows of the previous one', () => {
        render();
        component['changeQuery']({ page: 2, size: 25, sort: 'attendanceRate,desc' });
        const slow = new Subject<AttendanceOverview>();
        statisticsService.getOverview.and.returnValue(slow);

        component['changeGroup']('INSTRUMENT');
        expect(lastQuery().slice(1, 3)).toEqual(['INSTRUMENT', { page: 0, size: 25, sort: 'name,asc' }]);
        expect(text()).not.toContain('Anna Rossi');

        slow.next(overview({ groupBy: 'INSTRUMENT', rows: [{ id: 3, label: 'Tromba', eventType: null, indicators: indicators() }], totalRows: 1 }));
        expect(render().querySelector('app-attendance-table tbody')?.textContent).toContain('Tromba');
        expect(text()).toContain('Ogni socio conta per il primo strumento del profilo');
    });

    it('keeps the order but not the page when the period or a filter changes', () => {
        render();
        component['changeQuery']({ page: 1, size: 25, sort: 'expected,desc' });
        component['changeFilters']({ from: '2027-01-01', to: '2027-03-31' });
        component['changeFilters']({ instrumentId: 3 });

        expect(lastQuery().slice(0, 3)).toEqual([{ from: '2027-01-01', to: '2027-03-31', instrumentId: 3, eventType: null }, 'MEMBER', { page: 0, size: 25, sort: 'expected,desc' }]);
    });

    it('lists the events without a register, and reads them again for another period', () => {
        statisticsService.getUncoveredEvents.and.returnValue(of([{ eventId: 42, name: 'Prova di marzo', startDate: '2027-03-01T20:00:00Z', eventType: 'REHEARSAL' }]));
        render();
        expect(statisticsService.getUncoveredEvents).not.toHaveBeenCalled();

        component['toggleUncovered']();
        expect(render().querySelector('.statistics-uncovered a')?.getAttribute('href')).toBe('/calendar/42');
        component['toggleUncovered']();
        component['toggleUncovered']();
        expect(statisticsService.getUncoveredEvents).withContext('già letti').toHaveBeenCalledTimes(1);

        component['changeFilters']({ from: '2027-01-01', to: '2027-03-31' });
        expect(statisticsService.getUncoveredEvents).toHaveBeenCalledTimes(2);

        statisticsService.getUncoveredEvents.and.returnValue(throwError(() => new Error('500')));
        component['changeFilters']({ from: '2027-01-01', to: '2027-02-28' });
        expect(component['uncoveredOpen']).toBeFalse();
    });

    it('opens the detail of a member with the filters of the page', () => {
        render().querySelector<HTMLButtonElement>('app-attendance-table tbody button')!.click();

        const [dialog, config] = dialogService.open.calls.mostRecent().args;
        expect(dialog).toBe(AttendanceMemberDialogComponent);
        expect(config!.inputValues).toEqual({ userId: ANNA.id, name: 'Anna Rossi', filters: component['filters'] });
        dialogService.open.calls.reset();
        component['openMember']({ ...BRUNO, id: null });
        expect(dialogService.open).not.toHaveBeenCalled();
    });

    it('exports the open tab with its filters and order', () => {
        render();
        const createUrl = spyOn(URL, 'createObjectURL').and.returnValue('blob:report');
        const click = spyOn(HTMLAnchorElement.prototype, 'click');
        statisticsService.export.and.returnValue(of(new Blob(['x'])));
        component['changeFilters']({ from: '2027-01-01', to: '2027-03-31' });
        component['changeQuery']({ page: 1, size: 25, sort: 'expected,desc' });

        component['export']('xlsx');

        expect(statisticsService.export.calls.mostRecent().args.slice(0, 4)).toEqual([component['filters'], 'MEMBER', 'expected,desc', 'xlsx']);
        expect(createUrl).toHaveBeenCalled();
        expect((click.calls.mostRecent().object as HTMLAnchorElement).download).toBe('statistiche-presenze-2027-01-01-2027-03-31.xlsx');
        expect(component['exporting']).toBeFalse();

        statisticsService.export.and.returnValue(throwError(() => new Error('500')));
        component['export']('csv');
        expect(component['exporting']).toBeFalse();
    });

    it('explains a refused period where the statistics were, and works without the instruments', () => {
        instrumentsService.ensembleReference.and.returnValue(throwError(() => new Error('500')));
        statisticsService.getOverview.and.returnValue(throwError(() => new HttpErrorResponse({ status: 422, error: { message: 'error.calendar.statisticsPeriod.limit', args: { maximum: 12, history: 36 } } })));
        const shown = text();
        expect(shown).toContain('Statistiche non disponibili');
        expect(shown).toContain('Il periodo può durare al massimo 12 mesi e iniziare al più 36 mesi fa');
        expect(render().querySelector('app-attendance-table')).toBeNull();
        expect(render().querySelector('.statistics-filters__selects p-select')).toBeNull();

        statisticsService.getOverview.and.returnValue(of(overview()));
        component['load']();
        expect(text()).toContain('Anna Rossi');
    });
});
