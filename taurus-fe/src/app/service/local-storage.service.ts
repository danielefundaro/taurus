import { inject, Injectable } from '@angular/core';
import Keycloak from 'keycloak-js';
import { Preferences } from '../module';

/**
 * Local copy of the preferences of the user, so that the layout of the user shows at once while the server answers.
 *
 * As on the server, every key belongs to the user of the session in its tenant: on the same browser another user, or
 * the same user in another tenant, starts from their own copy. The keys written before, without user and tenant, are
 * ignored: at every start the preferences of the server replace the copy anyway.
 */
@Injectable({
    providedIn: 'root'
})
export class LocalStorageService {
    // Optional: the public pages have no session, and the tests of the services no Keycloak.
    private readonly keycloak = inject(Keycloak, { optional: true });

    public setItem(key: string, value: Preferences): void {
        localStorage.setItem(this.scoped(key), JSON.stringify(value));
    }

    public getItem(key: string): Preferences | null {
        const result: Preferences = JSON.parse(localStorage.getItem(this.scoped(key)) ?? '{}');
        return Object.keys(result).length > 0 ? result : null;
    }

    /** The key of the user of the session in its tenant; without a session, as on the public pages, one of the browser. */
    private scoped(key: string): string {
        const claims = this.keycloak?.tokenParsed;
        return claims?.sub ? `${claims['tenant'] ?? ''}:${claims.sub}:${key}` : `public:${key}`;
    }
}
