import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { EnsembleInstrument } from '../../module';
import { ConvocationReference, ConvocationReferenceService } from './convocation-reference.service';

describe('ConvocationReferenceService', () => {
    it('offers every instrument and the active people who take part in the events', () => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
        const http = TestBed.inject(HttpTestingController);
        const instruments = [{ id: 1, name: 'Flauto' }] as unknown as EnsembleInstrument[];

        let reference: ConvocationReference | undefined;
        TestBed.inject(ConvocationReferenceService)
            .load()
            .subscribe((value) => (reference = value));

        http.expectOne((request) => request.url.endsWith('/instruments/ensemble/reference')).flush(instruments);
        const people = http.expectOne((request) => request.url.endsWith('/users'));
        // Un filtro che non è un'istanza di Filter arriverebbe al server come «[object Object]», con risposta 400.
        expect(people.request.params.get('active.equals')).toBe('true');
        expect(people.request.params.has('active')).toBeFalse();
        people.flush({
            content: [
                { id: 1, name: 'Ada', lastName: 'Riva', roles: ['ROLE_USER'] },
                { id: 2, name: 'Ugo', lastName: 'Neri', roles: ['ROLE_USER_EXTERNAL'] },
                { id: 3, name: 'Eva', lastName: 'Blu', roles: ['ROLE_ADMIN'] }
            ]
        });

        expect(reference?.instruments).toEqual(instruments);
        expect(reference?.members.map((member) => member.label)).toEqual(['Neri Ugo', 'Riva Ada']);
        http.verify();
    });
});
