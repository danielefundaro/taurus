import { TestBed } from '@angular/core/testing';
import Keycloak from 'keycloak-js';
import { Preferences } from '../module';
import { LocalStorageService } from './local-storage.service';

describe('LocalStorageService', () => {
    const keycloak: { tokenParsed?: Record<string, unknown> } = {};
    const keys = ['band-a:user-1:darkTheme', 'band-a:user-2:darkTheme', 'band-b:user-1:darkTheme', 'public:darkTheme', 'darkTheme'];
    let service: LocalStorageService;

    const signIn = (tenant: string, sub: string): void => {
        keycloak.tokenParsed = { tenant, sub };
    };

    const dark = { id: 4, key: 'darkTheme', value: 'true' } as Preferences;

    beforeEach(() => {
        keycloak.tokenParsed = undefined;
        TestBed.configureTestingModule({ providers: [{ provide: Keycloak, useValue: keycloak }] });
        service = TestBed.inject(LocalStorageService);
    });

    afterEach(() => keys.forEach((key) => localStorage.removeItem(key)));

    it('keeps a copy for each user in each tenant', () => {
        signIn('band-a', 'user-1');
        service.setItem('darkTheme', dark);

        expect(service.getItem('darkTheme')).toEqual(dark);
        expect(localStorage.getItem('band-a:user-1:darkTheme')).toBe(JSON.stringify(dark));

        signIn('band-a', 'user-2');
        expect(service.getItem('darkTheme')).toBeNull();

        signIn('band-b', 'user-1');
        expect(service.getItem('darkTheme')).toBeNull();

        signIn('band-a', 'user-1');
        expect(service.getItem('darkTheme')).toEqual(dark);
    });

    it('ignores the keys written before, without user and tenant', () => {
        localStorage.setItem('darkTheme', JSON.stringify(dark));
        signIn('band-a', 'user-1');

        expect(service.getItem('darkTheme')).toBeNull();
    });

    it('keeps the copy of a page without session apart from the users', () => {
        service.setItem('darkTheme', dark);

        expect(localStorage.getItem('public:darkTheme')).toBe(JSON.stringify(dark));
        signIn('band-a', 'user-1');
        expect(service.getItem('darkTheme')).toBeNull();
    });
});
