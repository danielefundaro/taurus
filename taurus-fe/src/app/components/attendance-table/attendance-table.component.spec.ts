import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AttendanceGroup, AttendanceQuery, AttendanceRow } from '../../module';
import { ANNA, BRUNO, indicators, readable } from './attendance-fixtures';
import { AttendanceTableComponent } from './attendance-table.component';

describe('AttendanceTableComponent', () => {
    let fixture: ComponentFixture<AttendanceTableComponent>;
    const element = () => fixture.nativeElement as HTMLElement;

    function render(group: AttendanceGroup, rows: AttendanceRow[], query: AttendanceQuery = { page: 0, size: 25, sort: 'name,asc' }, totalRows = rows.length): AttendanceTableComponent {
        TestBed.configureTestingModule({ imports: [AttendanceTableComponent] });
        fixture = TestBed.createComponent(AttendanceTableComponent);
        for (const [name, value] of Object.entries({ group, rows, query, totalRows })) fixture.componentRef.setInput(name, value);
        fixture.detectChanges();
        return fixture.componentInstance;
    }

    const cells = (row: number) => Array.from(element().querySelectorAll('tbody tr')[row].children).map((cell) => readable(cell));

    it('shows the rates with their counts and a dash without a denominator', () => {
        render('MEMBER', [ANNA, BRUNO]);

        expect(cells(0)).toEqual(['Anna Rossi', '10', '70% 7 su 10', '66,7% 4 su 6', '60% 3 su 5', '2', '1', '0']);
        expect(cells(1)).toEqual(['Bruno Verdi', '1', '0% 0 su 1', '— 0 su 0', '— 0 su 0', '0', '0', '0']);
    });

    it('opens a member from the name, not an instrument or a kind of event', () => {
        const component = render('MEMBER', [ANNA]);
        const opened: AttendanceRow[] = [];
        component.member.subscribe((row) => opened.push(row));

        const button = element().querySelector<HTMLButtonElement>('tbody button')!;
        expect(button.getAttribute('aria-label')).toBe('Dettaglio per evento di Anna Rossi');
        button.click();
        expect(opened).toEqual([ANNA]);

        TestBed.resetTestingModule();
        render('INSTRUMENT', [{ id: null, label: null, eventType: null, indicators: indicators({ fewEvents: true }) }]);
        expect(element().querySelector('tbody button')).toBeNull();
        expect(cells(0)[0]).toBe('Senza strumento');
        expect(cells(0)[3]).toContain('dato poco significativo');
        expect(element().querySelector('thead th')?.textContent).toContain('Strumento');
    });

    it('asks the page for another order or another page', () => {
        const component = render('MEMBER', [ANNA, BRUNO], { page: 1, size: 25, sort: 'attendanceRate,desc' }, 80);
        const asked: AttendanceQuery[] = [];
        component.queryChange.subscribe((query) => asked.push(query));
        expect(component['sortField']).toBe('attendanceRate');
        expect(component['sortOrder']).toBe(-1);
        expect(asked).withContext('il primo caricamento è della pagina').toEqual([]);

        element().querySelectorAll<HTMLElement>('thead th')[1].click();
        expect(asked).toEqual([{ page: 0, size: 25, sort: 'expected,asc' }]);

        component['onLazyLoad']({ first: 100, rows: 50, sortField: 'expected', sortOrder: -1 });
        component['onLazyLoad']({ first: 25, rows: 25 });
        expect(asked.slice(1)).toEqual([
            { page: 2, size: 50, sort: 'expected,desc' },
            { page: 1, size: 25, sort: 'attendanceRate,desc' }
        ]);
    });

    it('says when nothing matches', () => {
        render('MEMBER', []);
        expect(element().textContent).toContain('Nessun evento concluso con partecipazioni attese o registrate');
    });
});
