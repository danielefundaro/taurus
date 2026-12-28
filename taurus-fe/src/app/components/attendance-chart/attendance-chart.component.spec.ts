import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AttendanceRow } from '../../module';
import { ANNA, BRUNO, indicators } from '../attendance-table/attendance-fixtures';
import { AttendanceChartComponent } from './attendance-chart.component';

describe('AttendanceChartComponent', () => {
    let fixture: ComponentFixture<AttendanceChartComponent>;

    function render(rows: AttendanceRow[]): AttendanceChartComponent {
        TestBed.configureTestingModule({ imports: [AttendanceChartComponent] });
        document.documentElement.style.setProperty('--p-primary-color', 'light-dark(rgb(4, 120, 87), rgb(52, 211, 153))');
        fixture = TestBed.createComponent(AttendanceChartComponent);
        fixture.componentRef.setInput('rows', rows);
        fixture.detectChanges();
        return fixture.componentInstance;
    }

    afterEach(() => document.documentElement.style.removeProperty('--p-primary-color'));

    it('repeats the attendance rates of the table, without a bar for who has none', () => {
        const component = render([ANNA, BRUNO]);

        expect(component['data']().labels).toEqual(['Anna Rossi']);
        expect(component['data']().datasets[0].data).toEqual([66.67]);
        const element = fixture.nativeElement as HTMLElement;
        expect(element.querySelector('canvas')).not.toBeNull();
        expect(element.querySelector('[aria-label*="gli stessi valori sono nella tabella"]')).not.toBeNull();
        expect(element.textContent).toContain('Manca 1 riga senza eventi con registro.');
    });

    it('gives the canvas a color it can draw, not the token of the theme', () => {
        const color = render([ANNA])['data']().datasets[0].backgroundColor;
        expect(color).toMatch(/^rgb\((4, 120, 87|52, 211, 153)\)$/);
    });

    it('explains every bar with its counts', () => {
        const component = render([ANNA, { ...ANNA, id: 3, indicators: indicators({ attendanceRate: 0.5, presences: 1, registeredEvents: 2, fewEvents: true }) }]);
        expect(component['describe']({ dataIndex: 0 })).toEqual(['66,7%: 4 su 6 eventi con registro']);
        expect(component['describe']({ dataIndex: 1 })).toEqual(['50%: 1 su 2 eventi con registro', 'Dato poco significativo']);
        const names = component['options']().scales!['y']!.ticks as unknown as { callback: (value: number, index: number) => string };
        expect(names.callback(0, 0)).toBe('Anna Rossi');
        const ticks = component['options']().scales!['x']!.ticks as { callback: (value: number) => string };
        expect(ticks.callback(25)).toBe('25%');
    });

    it('shortens the long names on the axis only', () => {
        const component = render([{ ...ANNA, label: 'Elena Maria Santacroce della Valle' }]);
        const names = component['options']().scales!['y']!.ticks as unknown as { callback: (value: number, index: number) => string };
        expect(names.callback(0, 0)).toBe('Elena Maria Santa…');
        expect(component['data']().labels).toEqual(['Elena Maria Santacroce della Valle']);
    });

    it('is absent when nobody has a rate', () => {
        render([BRUNO]);
        expect((fixture.nativeElement as HTMLElement).textContent?.trim()).toBe('');
    });
});
