import { computed, effect, Injectable, signal } from '@angular/core';
import { first, Subject } from 'rxjs';
import { Preferences } from '../module';
import { LocalStorageService } from './local-storage.service';
import { PreferencesService } from './preferences.service';

export interface LayoutConfig {
    preset?: string;
    primary?: string;
    surface?: string | null;
    darkTheme?: boolean;
    menuMode?: string;
}

interface LayoutState {
    staticMenuDesktopInactive?: boolean;
    overlayMenuActive?: boolean;
    configSidebarVisible?: boolean;
    staticMenuMobileActive?: boolean;
    menuHoverActive?: boolean;
}

interface MenuChangeEvent {
    key: string;
    routeEvent?: boolean;
}

/** Il valore come si salva fra le preferenze: `null` e la stringa vuota sono la stessa scelta. */
const storedValue = (value: unknown): string => (value == null ? '' : String(value));

const CONFIG_KEYS: readonly (keyof LayoutConfig)[] = ['preset', 'primary', 'surface', 'darkTheme', 'menuMode'];

const STATE_KEYS: readonly (keyof LayoutState)[] = ['staticMenuDesktopInactive', 'overlayMenuActive', 'configSidebarVisible', 'staticMenuMobileActive', 'menuHoverActive'];

/** Il valore salvato riletto con il tipo della sua chiave; `undefined` lascia quello in uso. */
const readValue = (key: string, value: string): unknown => {
    if (key === 'surface') return value || null;
    if (key === 'darkTheme' || (STATE_KEYS as readonly string[]).includes(key)) return value.toLowerCase().includes('true');
    return value || undefined;
};

/** Le scelte salvate, lette da `valueOf`, applicate sopra a quelle in uso. */
const restore = <T extends object>(current: T, keys: readonly (keyof T & string)[], valueOf: (key: string) => string | undefined): T => {
    const restored = { ...current };
    for (const key of keys) {
        const stored = valueOf(key);
        const value = stored === undefined ? undefined : readValue(key, stored);
        if (value !== undefined) restored[key] = value as T[typeof key];
    }
    return restored;
};

/** Due configurazioni sono uguali quando lo sono i valori che se ne salvano. */
const sameLayoutConfig = (a: LayoutConfig, b: LayoutConfig): boolean => {
    const keys = new Set([...Object.keys(a), ...Object.keys(b)] as (keyof LayoutConfig)[]);
    return [...keys].every((key) => storedValue(a[key]) === storedValue(b[key]));
};

@Injectable({
    providedIn: 'root'
})
export class LayoutService {
    _config: LayoutConfig = {
        preset: 'Aura',
        primary: 'emerald',
        surface: null,
        darkTheme: false,
        menuMode: 'static'
    };

    _state: LayoutState = {
        staticMenuDesktopInactive: false,
        overlayMenuActive: false,
        configSidebarVisible: false,
        staticMenuMobileActive: false,
        menuHoverActive: false
    };

    /**
     * All'avvio le preferenze del server e il configuratore riscrivono la configurazione con i
     * valori che ha già: quelle scritture non notificano, altrimenti ogni pagina partirebbe con la
     * transizione del tema, che per mezzo secondo copre la pagina e ne intercetta i clic.
     */
    layoutConfig = signal<LayoutConfig>(this._config, { equal: sameLayoutConfig });

    layoutState = signal<LayoutState>(this._state);

    private readonly configUpdate = new Subject<LayoutConfig>();

    private readonly overlayOpen = new Subject<any>();

    private readonly menuSource = new Subject<MenuChangeEvent>();

    private readonly resetSource = new Subject();

    private transitionRunning = false;

    menuSource$ = this.menuSource.asObservable();

    resetSource$ = this.resetSource.asObservable();

    configUpdate$ = this.configUpdate.asObservable();

    overlayOpen$ = this.overlayOpen.asObservable();

    theme = computed(() => (this.layoutConfig()?.darkTheme ? 'light' : 'dark'));

    isSidebarActive = computed(() => this.layoutState().overlayMenuActive || this.layoutState().staticMenuMobileActive);

    isDarkTheme = computed(() => this.layoutConfig().darkTheme);

    getPrimary = computed(() => this.layoutConfig().primary);

    getSurface = computed(() => this.layoutConfig().surface);

    isOverlay = computed(() => this.layoutConfig().menuMode === 'overlay');

    transitionComplete = signal<boolean>(false);

    private initialized = false;

    /** Whether the preferences of the server are read: until then the changes stay in the local copy. */
    private hydrated = false;

    /** The preferences of the user on the server, by key, as last sent or received. */
    private readonly saved = new Map<string, Preferences>();

    /** The keys whose preference the server is creating. */
    private readonly creating = new Set<string>();

    notificationNumber = signal<number>(0);

    constructor(
        private readonly preferencesService: PreferencesService,
        private readonly localStorageService: LocalStorageService
    ) {
        // The first screen already has the layout of the user, from the local copy; the server may correct it later.
        const local = (key: string) => this.localStorageService.getItem(key)?.value;
        this.layoutConfig.set(restore(this._config, CONFIG_KEYS, local));
        this.layoutState.set(restore(this._state, STATE_KEYS, local));

        effect(() => {
            const config = this.layoutConfig();
            this.onConfigUpdate();
            this.saveConfig(config);
        });

        effect(() => this.saveConfig(this.layoutState()));

        effect(() => {
            const config = this.layoutConfig();

            if (!this.initialized) {
                // The theme of the local copy is applied at once, without the transition of a change.
                this.initialized = true;
                this.toggleDarkMode(config);
                return;
            }

            this.handleDarkModeTransition(config);
        });
    }

    /**
     * Applies the preferences of the user read from the server, which win over the local copy and replace it. From
     * now on every change is saved on the server too; the keys the server has not got yet get the values in use.
     */
    hydrate(preferences: Preferences[]): void {
        const server = new Map(preferences.filter((preference) => preference.id).map((preference) => [preference.key, preference]));
        [...CONFIG_KEYS, ...STATE_KEYS].forEach((key) => {
            const preference = server.get(key);
            if (!preference) return;
            this.saved.set(key, preference);
            this.localStorageService.setItem(key, preference);
        });

        const valueOf = (key: string) => server.get(key)?.value;
        this.layoutConfig.update((config) => restore(config, CONFIG_KEYS, valueOf));
        this.layoutState.update((state) => restore(state, STATE_KEYS, valueOf));
        this.hydrated = true;

        const config = this.layoutConfig();
        const state = this.layoutState();
        CONFIG_KEYS.filter((key) => !server.has(key)).forEach((key) => this.persist(key, storedValue(config[key])));
        STATE_KEYS.filter((key) => !server.has(key)).forEach((key) => this.persist(key, storedValue(state[key])));
    }

    private handleDarkModeTransition(config: LayoutConfig): void {
        if ((document as any).startViewTransition) {
            this.startViewTransition(config);
        } else {
            this.toggleDarkMode(config);
            this.onTransitionEnd();
        }
    }

    private startViewTransition(config: LayoutConfig): void {
        if (this.transitionRunning) {
            this.toggleDarkMode(config);
            return;
        }

        this.transitionRunning = true;

        const transition = document.startViewTransition(() => {
            this.toggleDarkMode(config);
        });

        transition.finished.finally(() => {
            this.transitionRunning = false;
            this.onTransitionEnd();
        });
    }

    toggleDarkMode(config?: LayoutConfig): void {
        const _config = config || this.layoutConfig();
        if (_config.darkTheme) {
            document.documentElement.classList.add('app-dark');
        } else {
            document.documentElement.classList.remove('app-dark');
        }
    }

    private onTransitionEnd() {
        this.transitionComplete.set(true);
        setTimeout(() => {
            this.transitionComplete.set(false);
        });
    }

    onMenuToggle() {
        if (this.isOverlay()) {
            this.layoutState.update((prev) => ({ ...prev, overlayMenuActive: !this.layoutState().overlayMenuActive }));

            if (this.layoutState().overlayMenuActive) {
                this.overlayOpen.next(null);
            }
        }

        if (this.isDesktop()) {
            this.layoutState.update((prev) => ({ ...prev, staticMenuDesktopInactive: !this.layoutState().staticMenuDesktopInactive }));
        } else {
            this.layoutState.update((prev) => ({ ...prev, staticMenuMobileActive: !this.layoutState().staticMenuMobileActive }));

            if (this.layoutState().staticMenuMobileActive) {
                this.overlayOpen.next(null);
            }
        }
    }

    isDesktop() {
        return window.innerWidth > 991;
    }

    isMobile() {
        return !this.isDesktop();
    }

    onConfigUpdate() {
        this._config = { ...this.layoutConfig() };
        this.configUpdate.next(this.layoutConfig());
    }

    /**
     * Keeps the values in the local copy and, once the preferences of the server are read, on the server: before, the
     * defaults of the start would overwrite the choices of the user. In bootstrap mode and on the public pages the
     * preferences are never read, so they stay local.
     */
    private saveConfig(values: LayoutConfig | LayoutState): void {
        for (const [key, value] of Object.entries(values)) {
            const stored = storedValue(value);
            const local = this.localStorageService.getItem(key);
            if (local?.value !== stored) {
                this.localStorageService.setItem(key, Object.assign(new Preferences(), local, { key, value: stored }));
            }
            if (this.hydrated) this.persist(key, stored);
        }
    }

    /** Saves a value on the server: it updates the preference of the user, or creates it the first time. */
    private persist(key: string, value: string): void {
        const saved = this.saved.get(key);
        if (saved?.value === value || this.creating.has(key)) return;

        if (saved?.id) {
            const changed = Object.assign(new Preferences(), saved, { value });
            this.saved.set(key, changed);
            this.preferencesService
                .update(saved.id, changed)
                .pipe(first())
                .subscribe({ next: (result) => this.keep(result), error: () => undefined });
            return;
        }

        this.creating.add(key);
        this.preferencesService
            .create(Object.assign(new Preferences(), { key, value }))
            .pipe(first())
            .subscribe({
                next: (result) => {
                    this.creating.delete(key);
                    this.keep(result);
                },
                error: () => this.creating.delete(key)
            });
    }

    /** Records the preference the server answered with, and sends again a value the user changed in the meantime. */
    private keep(result: Preferences): void {
        const { key } = result;
        const values: Record<string, unknown> = { ...this.layoutState(), ...this.layoutConfig() };
        const current = storedValue(values[key]);
        this.saved.set(key, result);
        this.localStorageService.setItem(key, Object.assign(new Preferences(), result, { value: current }));
        if (result.value !== current) this.persist(key, current);
    }

    onMenuStateChange(event: MenuChangeEvent) {
        this.menuSource.next(event);
    }

    reset() {
        this.resetSource.next(true);
    }
}
