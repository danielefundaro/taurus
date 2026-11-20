import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { providePrimeNG } from 'primeng/config';
import { SelectModule } from 'primeng/select';
import { StateEnums, StateLabel, StateLabelsMap } from './state.enums';

@Component({
    standalone: true,
    imports: [FormsModule, SelectModule],
    template: `<p-select inputId="states" [options]="states" optionLabel="name" optionValue="code" [(ngModel)]="state" />`
})
class StateFieldComponent {
    states: StateLabel[] = StateLabelsMap;
    state: StateEnums | undefined = StateEnums.DRAFT;
}

describe('The state field of tracks, albums and events', () => {
    beforeEach(() => TestBed.configureTestingModule({ imports: [StateFieldComponent], providers: [providePrimeNG()] }));

    // The autocomplete of PrimeNG 22 showed the code of a state written by the model, «DRAFT», until a choice in the list.
    it('shows the label of the state read from the server, before any choice', async () => {
        const fixture = TestBed.createComponent(StateFieldComponent);
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const label = (fixture.nativeElement as HTMLElement).querySelector('.p-select-label');
        expect(label?.textContent?.trim()).toBe('Bozza');
    });
});
