import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AttendancePersonStatistics } from '../../module';
import { indicators, person, personEvent, readable } from '../attendance-table/attendance-fixtures';
import { AttendancePersonComponent } from './attendance-person.component';

describe('AttendancePersonComponent', () => {
    function render(statistics: AttendancePersonStatistics) {
        TestBed.configureTestingModule({ imports: [AttendancePersonComponent], providers: [provideRouter([])] });
        const fixture = TestBed.createComponent(AttendancePersonComponent);
        fixture.componentRef.setInput('statistics', statistics);
        fixture.detectChanges();
        return { component: fixture.componentInstance, element: fixture.nativeElement as HTMLElement };
    }

    const cells = (row: Element) => Array.from(row.querySelectorAll('td')).map((cell) => cell.textContent?.trim());

    it('shows every rate with its counts and one row per event', () => {
        const { component, element } = render(
            person({
                events: [
                    personEvent(),
                    personEvent({ eventId: 41, name: 'Prova', eventType: 'REHEARSAL', answer: null, present: false }),
                    personEvent({ eventId: 40, name: 'Riunione', eventType: 'OTHER', answer: 'UNAVAILABLE', registered: false, present: false }),
                    personEvent({ eventId: 39, name: 'Sfilata', expected: false, answer: null })
                ]
            })
        );

        const text = readable(element.querySelector('dl')!);
        expect(text).toContain('Tasso di risposta 70% 7 su 10 eventi attesi');
        expect(text).toContain('Tasso di presenza 66,7% 4 su 6 eventi con registro');
        expect(text).toContain('Affidabilità 60% 3 presenze su 5 disponibilità');
        expect(text).not.toContain('Presenze non attese');

        const rows = Array.from(element.querySelectorAll('tbody tr'));
        expect(cells(rows[0]).slice(1)).toEqual(['Concerto di Natale', 'Esibizione o concerto', 'Sì', 'Disponibile', 'Presente']);
        expect(cells(rows[1]).slice(1)).toEqual(['Prova', 'Prova', 'Sì', 'Nessuna risposta', 'Assente']);
        expect(cells(rows[2]).slice(1)).toEqual(['Riunione', 'Altro evento', 'Sì', 'Non disponibile', 'Presenze non registrate']);
        expect(cells(rows[3]).slice(1)).toEqual(['Sfilata', 'Esibizione o concerto', 'No', '—', 'Presente']);

        let opened = 0;
        component.opened.subscribe(() => opened++);
        const link = rows[0].querySelector('a')!;
        expect(link.getAttribute('href')).toBe('/calendar/42');
        link.addEventListener('click', (event) => event.preventDefault());
        link.click();
        expect(opened).toBe(1);
    });

    it('marks a rate on few events, the unexpected presences and a missing rate', () => {
        const { element } = render(person({ eventTypesAvailable: false, indicators: indicators({ fewEvents: true, reliability: null, available: 0, availableAbsent: 0, unexpectedPresences: 2 }) }));

        const text = readable(element.querySelector('dl')!);
        expect(text).toContain('dato poco significativo');
        expect(text).toContain('Affidabilità — 0 presenze su 0 disponibilità');
        expect(text).toContain('Presenze non attese 2');
        expect(element.querySelectorAll('thead th').length).withContext('senza preparazione manca il tipo').toBe(5);
    });

    it('says when the period holds nothing', () => {
        const { element } = render(person({ events: [] }));
        expect(element.textContent).toContain('Nessun evento nel periodo');
        expect(element.querySelector('dl')).toBeNull();
    });
});
