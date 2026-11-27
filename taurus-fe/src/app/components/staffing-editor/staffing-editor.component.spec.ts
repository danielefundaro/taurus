import { ComponentFixture, TestBed } from '@angular/core/testing';
import { EnsembleInstrument, StaffingCoverage } from '../../module';
import { StaffingDraftRow } from '../convocation-editor/convocation-draft';
import { StaffingEditorComponent } from './staffing-editor.component';

const instruments = [
    { id: 1, name: 'Flauto' },
    { id: 3, name: 'Tromba' }
] as unknown as EnsembleInstrument[];
const trumpet: StaffingDraftRow = { instrumentId: 3, instrumentName: 'Tromba', requiredCount: 4 };
const coverage: StaffingCoverage = { instrumentId: 3, instrumentName: 'Tromba', required: 4, available: 2, unavailable: 1, missing: 5, present: null };

describe('StaffingEditorComponent', () => {
    let fixture: ComponentFixture<StaffingEditorComponent>;
    let emitted: StaffingDraftRow[][];

    const state = () => fixture.componentInstance as unknown as Record<string, any>;
    const cells = () => Array.from(fixture.nativeElement.querySelectorAll('tbody td') as NodeListOf<HTMLElement>).map((cell) => cell.textContent?.trim());

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [StaffingEditorComponent] });
        fixture = TestBed.createComponent(StaffingEditorComponent);
        emitted = [];
        fixture.componentInstance.rowsChange.subscribe((rows) => emitted.push(rows));
        fixture.componentRef.setInput('instruments', instruments);
    });

    const show = (rows: StaffingDraftRow[], saved?: StaffingCoverage[]) => {
        fixture.componentRef.setInput('rows', rows);
        fixture.componentRef.setInput('coverage', saved);
        fixture.detectChanges();
    };

    it('adds an instrument once and starts again from one person', () => {
        show([trumpet]);
        expect(state()['selectable'].map((instrument: EnsembleInstrument) => instrument.name)).toEqual(['Flauto']);

        state()['selectedInstrumentId'] = 1;
        state()['requiredCount'] = 2;
        state()['add']();

        expect(emitted).toEqual([[trumpet, { instrumentId: 1, instrumentName: 'Flauto', requiredCount: 2 }]]);
        expect(state()['selectedInstrumentId']).toBeUndefined();
        expect(state()['requiredCount']).toBe(1);

        state()['add']();
        expect(emitted.length).withContext('no instrument chosen').toBe(1);
    });

    it('changes and removes a row without touching the others', () => {
        const flute = { instrumentId: 1, instrumentName: 'Flauto', requiredCount: 1 };
        show([trumpet, flute]);

        state()['changeCount'](trumpet, 5);
        state()['remove'](trumpet);

        expect(emitted).toEqual([[{ ...trumpet, requiredCount: 5 }, flute], [flute]]);
    });

    it('compares the required people with the answers, following the quantity being edited', () => {
        show([trumpet], [coverage]);
        expect(cells().slice(2, 6)).toEqual(['2', '1', '5', 'Mancano 2']);

        show([{ ...trumpet, requiredCount: 2 }], [coverage]);
        expect(cells()[5]).toBe('Coperto');
    });

    it('adds who came once the event has started', () => {
        show([trumpet], [{ ...coverage, present: 3 }]);

        expect(fixture.nativeElement.querySelector('thead').textContent).toContain('Presenti');
        expect(cells().slice(2, 7)).toEqual(['2', '1', '5', '3', 'Manca 1']);
    });

    it('leaves the coverage of a new row to the save, and shows none for an event still to create', () => {
        show([{ instrumentId: 1, instrumentName: 'Flauto', requiredCount: 1 }], [coverage]);
        expect(cells()[2]).toBe('Si calcola dopo il salvataggio');

        show([trumpet]);
        expect(fixture.nativeElement.querySelector('thead').textContent).not.toContain('Disponibili');
    });

    it('tells an invalid quantity and an empty staffing', () => {
        show([{ ...trumpet, requiredCount: 0 }]);
        expect(fixture.nativeElement.querySelector('[role="alert"]').textContent).toContain('da 1 a 99');

        show([]);
        expect(fixture.nativeElement.textContent).toContain('Nessun organico richiesto');
    });
});
