import { TestBed } from '@angular/core/testing';
import { Observable, of } from 'rxjs';
import { Preferences } from '../module';
import { LayoutService } from './layout.service';
import { LocalStorageService } from './local-storage.service';
import { PreferencesService } from './preferences.service';

describe('LayoutService', () => {
    let preferencesService: jasmine.SpyObj<PreferencesService>;
    let storage: Map<string, Preferences>;
    let service: LayoutService;

    const preference = (id: number, key: string, value: string): Preferences => ({ id, key, value }) as Preferences;

    const start = (): void => {
        service = TestBed.inject(LayoutService);
        TestBed.tick();
    };

    beforeEach(() => {
        // Headless Chrome does not render view transitions: run the update callback directly
        spyOn(document as any, 'startViewTransition').and.callFake((update: () => void) => {
            update();
            return { finished: Promise.resolve() };
        });
        storage = new Map();
        preferencesService = jasmine.createSpyObj<PreferencesService>('PreferencesService', ['create', 'update']);
        preferencesService.create.and.callFake((created: Preferences) => of({ ...created, id: 90 } as Preferences));
        preferencesService.update.and.callFake((id: number, updated: Preferences) => of({ ...updated, id } as Preferences));
        const localStorageService = jasmine.createSpyObj<LocalStorageService>('LocalStorageService', ['getItem', 'setItem']);
        localStorageService.getItem.and.callFake((key: string) => storage.get(key) ?? null);
        localStorageService.setItem.and.callFake((key: string, value: Preferences) => {
            storage.set(key, value);
        });

        TestBed.configureTestingModule({
            providers: [
                { provide: PreferencesService, useValue: preferencesService },
                { provide: LocalStorageService, useValue: localStorageService }
            ]
        });
    });

    afterEach(() => document.documentElement.classList.remove('app-dark'));

    describe('at start', () => {
        it('shows at once the layout of the local copy, without a transition', () => {
            storage.set('darkTheme', preference(1, 'darkTheme', 'true'));
            storage.set('primary', preference(2, 'primary', 'blue'));
            storage.set('staticMenuDesktopInactive', preference(3, 'staticMenuDesktopInactive', 'true'));

            start();

            expect(service.layoutConfig()).toEqual(jasmine.objectContaining({ darkTheme: true, primary: 'blue', preset: 'Aura' }));
            expect(service.layoutState().staticMenuDesktopInactive).toBeTrue();
            expect(document.documentElement.classList).toContain('app-dark');
            expect(document.startViewTransition as jasmine.Spy).not.toHaveBeenCalled();
        });

        // The reported error: the defaults of the start overwrote on the server the dark theme of the user.
        it('saves nothing on the server before reading its preferences', () => {
            storage.set('darkTheme', preference(1, 'darkTheme', 'false'));

            start();
            service.layoutConfig.update((config) => ({ ...config, primary: 'blue' }));
            TestBed.tick();

            expect(preferencesService.update).not.toHaveBeenCalled();
            expect(preferencesService.create).not.toHaveBeenCalled();
            expect(storage.get('primary')?.value).toBe('blue');
        });
    });

    describe('with the preferences of the server', () => {
        const all = (overrides: Preferences[]): Preferences[] => {
            const values: Record<string, string> = {
                preset: 'Aura',
                primary: 'emerald',
                surface: '',
                darkTheme: 'false',
                menuMode: 'static',
                staticMenuDesktopInactive: 'false',
                overlayMenuActive: 'false',
                configSidebarVisible: 'false',
                staticMenuMobileActive: 'false',
                menuHoverActive: 'false'
            };
            const defaults = Object.entries(values).map(([key, value], index) => preference(index + 1, key, value));
            return defaults.map((item) => overrides.find((override) => override.key === item.key) ?? item);
        };

        it('lets the server win over the local copy, and replaces the copy', () => {
            storage.set('darkTheme', preference(4, 'darkTheme', 'false'));
            storage.set('primary', preference(2, 'primary', 'emerald'));
            start();

            service.hydrate(all([preference(4, 'darkTheme', 'true'), preference(2, 'primary', 'blue')]));
            TestBed.tick();

            expect(service.layoutConfig()).toEqual(jasmine.objectContaining({ darkTheme: true, primary: 'blue' }));
            expect(storage.get('darkTheme')).toEqual(jasmine.objectContaining({ id: 4, value: 'true' }));
            expect(storage.get('primary')).toEqual(jasmine.objectContaining({ id: 2, value: 'blue' }));
            expect(preferencesService.update).not.toHaveBeenCalled();
            expect(preferencesService.create).not.toHaveBeenCalled();
        });

        it('restores the state of the menu', () => {
            start();

            service.hydrate(all([preference(6, 'staticMenuDesktopInactive', 'true')]));
            TestBed.tick();

            expect(service.layoutState().staticMenuDesktopInactive).toBeTrue();
            expect(preferencesService.update).not.toHaveBeenCalled();
        });

        it('saves a change of the user on the server', () => {
            start();
            service.hydrate(all([]));
            TestBed.tick();

            service.layoutConfig.update((config) => ({ ...config, darkTheme: true }));
            TestBed.tick();

            expect(preferencesService.update).toHaveBeenCalledOnceWith(4, jasmine.objectContaining({ key: 'darkTheme', value: 'true' }));
            expect(storage.get('darkTheme')).toEqual(jasmine.objectContaining({ id: 4, value: 'true' }));
        });

        it('creates once the preferences the server has not got yet', () => {
            storage.set('primary', preference(0, 'primary', 'blue'));
            start();

            service.hydrate(all([]).filter((item) => item.key !== 'primary'));
            TestBed.tick();

            expect(preferencesService.create).toHaveBeenCalledOnceWith(jasmine.objectContaining({ key: 'primary', value: 'blue' }));
            expect(storage.get('primary')).toEqual(jasmine.objectContaining({ id: 90, value: 'blue' }));

            service.layoutConfig.update((config) => ({ ...config, primary: 'teal' }));
            TestBed.tick();

            expect(preferencesService.create).toHaveBeenCalledTimes(1);
            expect(preferencesService.update).toHaveBeenCalledOnceWith(90, jasmine.objectContaining({ key: 'primary', value: 'teal' }));
        });

        it('sends again a value changed while the server was saving the previous one', () => {
            start();
            service.hydrate(all([]));
            TestBed.tick();
            const answers: ((value: Preferences) => void)[] = [];
            preferencesService.update.and.callFake(
                () =>
                    new Observable<Preferences>((subscriber) => {
                        answers.push((value) => {
                            subscriber.next(value);
                            subscriber.complete();
                        });
                    })
            );

            service.layoutConfig.update((config) => ({ ...config, primary: 'blue' }));
            TestBed.tick();
            service.layoutConfig.update((config) => ({ ...config, primary: 'teal' }));
            TestBed.tick();
            answers.shift()!(preference(2, 'primary', 'blue'));

            expect(preferencesService.update.calls.allArgs().map(([, sent]) => sent.value)).toEqual(['blue', 'teal', 'teal']);
            expect(storage.get('primary')?.value).toBe('teal');
        });
    });

    // At start-up the server preferences and the configurator write back the values the layout already has.
    it('neither animates nor notifies when the configuration gets the values it already has', () => {
        start();
        const startTransition = document.startViewTransition as jasmine.Spy;
        const updates = jasmine.createSpy('configUpdate');
        service.configUpdate$.subscribe(updates);
        const current = service.layoutConfig();

        service.layoutConfig.update((config) => ({ ...config, preset: 'Aura', primary: 'emerald', surface: '', darkTheme: false }));
        TestBed.tick();

        expect(service.layoutConfig()).toBe(current);
        expect(startTransition).not.toHaveBeenCalled();
        expect(updates).not.toHaveBeenCalled();
    });

    it('still animates a change of theme', () => {
        start();
        const startTransition = document.startViewTransition as jasmine.Spy;

        service.layoutConfig.update((config) => ({ ...config, darkTheme: true }));
        TestBed.tick();

        expect(startTransition).toHaveBeenCalledTimes(1);
        expect(document.documentElement.classList).toContain('app-dark');
    });
});
