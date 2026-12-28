import { registerLocaleData } from '@angular/common';
import { HttpRequest, provideHttpClient, withXhr } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeIt from '@angular/common/locales/it';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { ConfirmationService } from 'primeng/api';
import { RoleEnums } from '../../../constants';
import { DateConverterPipe } from '../../../pipe';
import { KeycloakService, TenantFeatureService, ToastService } from '../../../service';
import { DetailComponent } from './detail.component';

registerLocaleData(localeIt);

describe('DetailComponent convocation', () => {
    let http: HttpTestingController;
    let requested: string[];
    let event: Record<string, unknown>;
    let failConvocation: boolean;

    const convocation = {
        version: 4,
        mode: 'SELECTED',
        rules: [{ type: 'USER', userId: 3, name: 'Zoe', lastName: 'Zani' }],
        invitees: [{ userId: 3, name: 'Zoe', lastName: 'Zani', instrumentId: 2, instrumentName: 'Clarinetto', instrumentOverridden: false, origin: 'USER', active: true, answer: null, present: false }],
        availableNotInvited: [],
        matchingNotInvited: [],
        invitedNotMatching: [],
        staffing: []
    };
    const series = { id: 7, entityVersion: 6, exceptionCount: 3, occurrenceCount: 9, template: {}, recurrence: { frequency: 'WEEKLY', interval: 1, weekDays: ['MO'], end: { type: 'COUNT', count: 9 } } };
    const users = [
        { id: 1, name: 'Ada', lastName: 'Abba' },
        { id: 2, name: 'Bruno', lastName: 'Bosi' },
        { id: 3, name: 'Zoe', lastName: 'Zani' }
    ];

    function setUp(role: RoleEnums, enabled: boolean): void {
        TestBed.configureTestingModule({
            providers: [
                provideRouter([{ path: 'calendar/:id', component: DetailComponent }]),
                provideHttpClient(withXhr()),
                provideHttpClientTesting(),
                ConfirmationService,
                DateConverterPipe,
                { provide: KeycloakService, useValue: { currentUserRole: role, isAdmin: role === RoleEnums.ADMIN, isTenantManager: role === RoleEnums.ADMIN, isUser: role === RoleEnums.USER, isUserExternal: false } },
                { provide: ToastService, useValue: jasmine.createSpyObj<ToastService>('ToastService', ['success', 'info', 'warn', 'error']) },
                {
                    provide: TenantFeatureService,
                    useValue: {
                        financeEnabled: signal(false),
                        inventoryEnabled: signal(false),
                        eventPreparationEnabled: signal(false),
                        webPushRemindersEnabled: signal(false),
                        eventPayoutsEnabled: signal(false),
                        eventConvocationsEnabled: signal(enabled)
                    }
                }
            ]
        });
        http = TestBed.inject(HttpTestingController);
        requested = [];
    }

    function respond(request: HttpRequest<unknown>): object | null {
        const path = new URL(request.url).pathname.replace('/api', '');
        if (path === '/users/me') return { id: 1 };
        if (path.endsWith('/calendar-events/42/convocation')) return convocation;
        if (path.endsWith('/calendar-event-series/7/convocation')) return { version: 2, mode: 'ALL', rules: [], staffing: [] };
        if (path.endsWith('/calendar-event-series/7')) return structuredClone(series);
        if (path.endsWith('/calendar-events/42')) return { ...event };
        if (path === '/instruments/ensemble/reference') return [{ id: 2, name: 'Clarinetto', family: 'WOODWINDS' }];
        if (path === '/users') return { content: users, totalElements: 3 };
        return null;
    }

    function serve(harness: RouterTestingHarness): void {
        for (let round = 0; round < 10; round++) {
            const pending = http.match(() => true);
            if (!pending.length) return;
            pending.forEach((request) => {
                requested.push(`${request.request.method} ${new URL(request.request.url).pathname.replace('/api', '')}`);
                if (failConvocation && request.request.url.endsWith('/convocation')) request.flush({}, { status: 500, statusText: 'Error' });
                else request.flush(respond(request.request));
            });
            harness.detectChanges();
        }
    }

    async function open(role: RoleEnums, enabled = true) {
        setUp(role, enabled);
        const harness = await RouterTestingHarness.create();
        const component = await harness.navigateByUrl('/calendar/42', DetailComponent);
        serve(harness);
        return { harness, component: component as unknown as Record<string, any>, element: harness.routeNativeElement as HTMLElement };
    }

    const lastNames = (component: Record<string, any>) => component['presenceRows'].map((row: { lastName: string }) => row.lastName);

    beforeEach(() => {
        failConvocation = false;
        event = { id: 42, name: 'Prova', state: 'PUBLIC', startDate: '2026-10-20T20:00:00+02:00', availableUsers: [], unavailableUsers: [], presentUsers: [{ index: 2, name: 'Bruno', lastName: 'Bosi' }] };
    });

    it('gives the managers the two panels and puts the invitees first in the register', async () => {
        const { component, element } = await open(RoleEnums.ADMIN);

        expect(element.querySelector('#convocation')).not.toBeNull();
        expect(element.querySelector('#staffing')).not.toBeNull();
        expect(component['started']).toBeTrue();
        expect(lastNames(component)).toEqual(['Zani', 'Abba', 'Bosi']);
        const tagged = Array.from(element.querySelectorAll('#presence tbody tr')).filter((row) => row.textContent?.includes('Non convocato'));
        expect(tagged.length).toBe(1);
        expect(tagged[0].textContent).toContain('Bosi');
    });

    it('reads no convocation while the feature is off', async () => {
        const { component, element } = await open(RoleEnums.ADMIN, false);

        expect(element.querySelector('#convocation')).toBeNull();
        expect(requested.some((request) => request.includes('/convocation'))).toBeFalse();
        expect(lastNames(component)).toEqual(['Abba', 'Bosi', 'Zani']);
    });

    it('keeps the order of the register while the presences are being recorded', async () => {
        const { harness, component } = await open(RoleEnums.ADMIN);
        component['isDirtyPresence'] = true;
        component['presenceRows'].reverse();

        component['onConvocationChanged']({ ...convocation, invitees: [] });
        serve(harness);

        expect(lastNames(component)).toEqual(['Bosi', 'Abba', 'Zani']);
        expect(component['presenceRows'].some((row: { invited: boolean }) => row.invited)).toBeFalse();
    });

    it('updates what the event says of its audience without touching the form being edited', async () => {
        event['seriesId'] = 7;
        const { harness, component } = await open(RoleEnums.ADMIN);
        component['event'].name = 'Nome ancora da salvare';
        component['series'].recurrence.interval = 4;
        event = { ...event, seriesException: true, convoked: true, convocationInstrumentName: 'Clarinetto' };

        component['onConvocationChanged'](convocation);
        serve(harness);

        expect(component['event'].name).toBe('Nome ancora da salvare');
        expect(component['series'].recurrence.interval).toBe(4);
        expect(component['series'].entityVersion).toBe(6);
        expect(component['event'].seriesException).toBeTrue();
        expect(component['otherSeriesExceptions']).toBe(2);
        expect(component['ownConvocation'].label).toBe('Convocato · Clarinetto');
    });

    it('lists the panels with changes in the exit guard', async () => {
        const { component } = await open(RoleEnums.ADMIN);

        component['setConvocationUnitDirty']({ unit: 'convocazione', dirty: true });
        component['setConvocationUnitDirty']({ unit: 'organico', dirty: true });

        expect(component['dirtyUnitLabels']).toEqual(['convocazione', 'organico']);
    });

    it('offers to retry a convocation that could not be loaded', async () => {
        failConvocation = true;
        const { harness, component, element } = await open(RoleEnums.ADMIN);
        expect(element.textContent).toContain('Convocazione non disponibile');

        failConvocation = false;
        component['reloadConvocation']();
        serve(harness);

        expect(element.textContent).not.toContain('Convocazione non disponibile');
        expect(element.querySelector('#convocation')).not.toBeNull();
    });

    it('tells members they are not invited, and lets them answer anyway', async () => {
        event = { ...event, convoked: false, expectedToRespond: false };
        const { element } = await open(RoleEnums.USER);

        expect(element.querySelector('#convocation')).toBeNull();
        expect(requested.some((request) => request.endsWith('/convocation'))).toBeFalse();
        expect(element.querySelector('app-page-header')?.textContent).toContain('Non convocato');
        expect(element.textContent).toContain('Non sei tra i convocati');
        expect(Array.from(element.querySelectorAll('button')).some((button) => button.textContent?.includes('Sono disponibile'))).toBeTrue();
    });

    it('tells the invitees which instrument they are expected with', async () => {
        event = { ...event, convoked: true, expectedToRespond: true, convocationInstrumentName: 'Clarinetto' };
        const { element } = await open(RoleEnums.USER);

        expect(element.querySelector('app-page-header')?.textContent).toContain('Convocato · Clarinetto');
        expect(element.textContent).toContain('Sei tra i convocati per Clarinetto: la tua risposta è attesa.');
    });
});
