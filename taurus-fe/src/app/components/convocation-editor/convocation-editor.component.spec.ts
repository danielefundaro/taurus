import { ComponentFixture, fakeAsync, TestBed, tick } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { StateEnums } from '../../constants';
import { ConvocationPreview, EnsembleInstrument } from '../../module';
import { EventConvocationsService } from '../../service';
import { ConvocationDraft, emptyDraft, familyShortcuts } from './convocation-draft';
import { ConvocationEditorComponent } from './convocation-editor.component';

const instruments = [
    { id: 1, name: 'Flauto', family: 'WOODWINDS' },
    { id: 2, name: 'Clarinetto', family: 'WOODWINDS' },
    { id: 3, name: 'Tromba', family: 'TRUMPETS' }
] as unknown as EnsembleInstrument[];

describe('ConvocationEditorComponent', () => {
    let fixture: ComponentFixture<ConvocationEditorComponent>;
    let preview: jasmine.Spy;
    let drafts: ConvocationDraft[];

    const result = (changes: Partial<ConvocationPreview> = {}): ConvocationPreview => ({ count: 2, invitees: [{ userId: 8, name: 'Ada', lastName: 'Riva', instrumentName: 'Clarinetto' }], incompatible: [], ...changes });
    const text = () => fixture.nativeElement.textContent as string;

    beforeEach(() => {
        preview = jasmine.createSpy('preview').and.callFake(() => of(result()));
        TestBed.configureTestingModule({ imports: [ConvocationEditorComponent], providers: [{ provide: EventConvocationsService, useValue: { preview } }] });
        fixture = TestBed.createComponent(ConvocationEditorComponent);
        drafts = [];
        fixture.componentInstance.draftChange.subscribe((draft) => drafts.push(draft));
        fixture.componentRef.setInput('instruments', instruments);
        fixture.componentRef.setInput('members', [{ id: 8, label: 'Riva Ada', instruments: 'Clarinetto', external: false }]);
        fixture.componentRef.setInput('state', StateEnums.PUBLIC);
    });

    const show = (draft: Partial<ConvocationDraft>) => {
        fixture.componentRef.setInput('draft', { ...emptyDraft(), ...draft });
        fixture.detectChanges();
    };

    it('asks for nothing while the event addresses the whole association', fakeAsync(() => {
        show({ instrumentIds: [1] });
        tick(500);

        expect(preview).not.toHaveBeenCalled();
        expect(text()).toContain('L’evento si rivolge a tutti i soci');
        expect(text()).not.toContain('Esclusioni');
    }));

    it('shows how many people match the criteria, once for a burst of changes', fakeAsync(() => {
        show({ mode: 'SELECTED', instrumentIds: [1] });
        tick(100);
        show({ mode: 'SELECTED', instrumentIds: [1, 2] });
        tick(500);
        fixture.detectChanges();

        expect(preview).toHaveBeenCalledTimes(1);
        expect(preview.calls.mostRecent().args[0]).toEqual({
            state: 'PUBLIC',
            rules: [
                { type: 'INSTRUMENT', instrumentId: 1 },
                { type: 'INSTRUMENT', instrumentId: 2 }
            ]
        });
        expect(text()).toContain('2 persone corrispondono ai criteri.');
        expect(text()).toContain('Riva Ada');
    }));

    it('names who would not see the event in this state', fakeAsync(() => {
        preview.and.returnValue(of(result({ count: 1, incompatible: [{ userId: 9, name: 'Ugo', lastName: 'Neri' }] })));
        show({ mode: 'SELECTED', userIds: [8, 9] });
        tick(500);
        fixture.detectChanges();

        expect(text()).toContain('1 persona corrisponde ai criteri.');
        expect(text()).toContain('Neri Ugo: non vedrebbe l’evento in questo stato.');
    }));

    it('explains what is missing instead of asking for an empty preview', fakeAsync(() => {
        show({ mode: 'SELECTED', excludedUserIds: [8] });
        tick(500);
        fixture.detectChanges();

        expect(preview).not.toHaveBeenCalled();
        expect(text()).toContain('Scegli almeno uno strumento o una persona.');
    }));

    it('asks again after a preview that could not be calculated', fakeAsync(() => {
        preview.and.returnValue(throwError(() => new Error('offline')));
        show({ mode: 'SELECTED', instrumentIds: [1] });
        tick(500);
        fixture.detectChanges();
        expect(text()).not.toContain('corrisponde');

        preview.and.returnValue(of(result({ count: 0, invitees: [] })));
        show({ mode: 'SELECTED', instrumentIds: [3] });
        tick(500);
        fixture.detectChanges();
        expect(text()).toContain('Nessuna persona corrisponde ai criteri.');
    }));

    it('adds a whole family and takes it away when it is already there', () => {
        const woodwinds = familyShortcuts(instruments).find((shortcut) => shortcut.instrumentIds.includes(1))!;
        show({ mode: 'SELECTED', instrumentIds: [3, 1] });
        const button = () => Array.from(fixture.nativeElement.querySelectorAll('[role="group"] button') as NodeListOf<HTMLButtonElement>).find((value) => value.textContent?.includes(woodwinds.label))!;

        expect(button().getAttribute('aria-pressed')).toBe('false');
        button().click();
        expect(drafts.at(-1)?.instrumentIds).toEqual([3, 1, 2]);

        show({ mode: 'SELECTED', instrumentIds: [3, 1, 2] });
        expect(button().getAttribute('aria-pressed')).toBe('true');
        button().click();
        expect(drafts.at(-1)?.instrumentIds).toEqual([3]);
    });

    it('keeps the focus on the field after a click in the open list, so that Esc closes the list and not the dialog around it', async () => {
        show({ mode: 'SELECTED', instrumentIds: [3] });
        await fixture.whenStable();
        fixture.detectChanges();
        document.body.appendChild(fixture.nativeElement);
        const field = fixture.nativeElement.querySelector('#convocationInstruments') as HTMLElement;
        const escaped = jasmine.createSpy('escape');
        document.addEventListener('keydown', escaped);
        try {
            field.click();
            fixture.detectChanges();
            const option = Array.from(document.querySelectorAll('.p-select-overlay [role="option"]') as NodeListOf<HTMLElement>).find((value) => value.textContent?.includes('Flauto'))!;
            (document.activeElement as HTMLElement | null)?.blur();
            option.click();
            fixture.detectChanges();

            expect(drafts.at(-1)?.instrumentIds).toEqual([3, 1]);
            expect(document.activeElement).toBe(field);
            field.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', bubbles: true, cancelable: true }));
            expect(escaped).not.toHaveBeenCalled();
        } finally {
            document.removeEventListener('keydown', escaped);
        }
    });

    it('names the chosen instruments and people, also when they are gone', () => {
        show({ mode: 'SELECTED', instrumentIds: [99, 3, 2], userIds: [8], excludedUserIds: [77] });

        const chips = Array.from(fixture.nativeElement.querySelectorAll('p-chip') as NodeListOf<HTMLElement>).map((chip) => chip.textContent?.trim());
        expect(chips).toEqual(['Clarinetto', 'Tromba', 'Strumento non più disponibile', 'Riva Ada', 'Persona non più attiva']);

        (fixture.nativeElement.querySelector('button[aria-label="Togli Clarinetto"]') as HTMLButtonElement).click();
        expect(drafts.at(-1)?.instrumentIds).toEqual([99, 3]);
        (fixture.nativeElement.querySelector('button[aria-label="Togli Persona non più attiva"]') as HTMLButtonElement).click();
        expect(drafts.at(-1)?.excludedUserIds).toEqual([]);
    });
});
