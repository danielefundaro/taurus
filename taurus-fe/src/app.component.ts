import { Component, HostListener, OnInit, ChangeDetectionStrategy } from '@angular/core';
import { RouterModule } from '@angular/router';
import { ButtonModule } from 'primeng/button';
import { ConfirmDialogModule } from 'primeng/confirmdialog';
import { ToastModule } from 'primeng/toast';
import { first, switchMap } from 'rxjs';
import { LoadingSpinnerComponent } from './app/components/loading-spinner/loading-spinner.component';
import { publicPage } from './app/constants';
import { Page, Preferences, PreferencesCriteria } from './app/module';
import { AppUpdateService, LayoutService, ListLayoutService, LocalStorageService, PreferencesService, PushNotificationService, TenantStatusService } from './app/service';

@Component({
    selector: 'app-root',
    standalone: true,
    imports: [RouterModule, ButtonModule, ConfirmDialogModule, ToastModule, LoadingSpinnerComponent],
    templateUrl: './app.component.html',
    changeDetection: ChangeDetectionStrategy.Eager,
    providers: [PreferencesService]
})
export class AppComponent implements OnInit {
    readonly updateToastKey = AppUpdateService.TOAST_KEY;

    constructor(
        private readonly localStorageService: LocalStorageService,
        private readonly preferencesService: PreferencesService,
        private readonly layoutService: LayoutService,
        private readonly pushNotificationService: PushNotificationService,
        private readonly listLayoutService: ListLayoutService,
        private readonly appUpdateService: AppUpdateService,
        private readonly tenantStatusService: TenantStatusService
    ) {}

    ngOnInit(): void {
        this.appUpdateService.init();
        // The public pages have no session: no tenant, notices or preferences to read.
        if (publicPage()) return;
        this.tenantStatusService.load().subscribe((status) => {
            // In modalità bootstrap il tenant non ha schema: niente notifiche, push né preferenze da leggere.
            if (status.provisioned) {
                this.loadTenantData();
            } else {
                this.listLayoutService.hydrate([]);
            }
        });
    }

    private loadTenantData(): void {
        // The count of the unread notices is kept by NotificationCenterService, started by the layout.
        this.pushNotificationService.init();

        this.preferencesService
            .count()
            .pipe(
                first(),
                switchMap((count: any) => {
                    const criteria = new PreferencesCriteria();
                    criteria.size = count;
                    criteria.page = 0;

                    return this.preferencesService.getAll(criteria).pipe(first());
                })
            )
            .subscribe({
                next: (result?: Page<Preferences>) => {
                    this.listLayoutService.hydrate(result?.content ?? []);
                    if (!result?.empty) {
                        result?.content.forEach((preference: Preferences) => {
                            this.localStorageService.setItem(preference.key, preference);

                            switch (preference.key) {
                                case 'preset':
                                    this.layoutService.layoutConfig.update((state) => ({ ...state, preset: preference.value! }));
                                    break;
                                case 'primary':
                                    this.layoutService.layoutConfig.update((state) => ({ ...state, primary: preference.value! }));
                                    break;
                                case 'menuMode':
                                    this.layoutService.layoutConfig.update((state) => ({ ...state, menuMode: preference.value! }));
                                    break;
                                case 'surface':
                                    this.layoutService.layoutConfig.update((state) => ({ ...state, surface: preference.value! }));
                                    break;
                                case 'darkTheme':
                                    this.layoutService.layoutConfig.update((state) => ({ ...state, darkTheme: preference.value?.toLowerCase().includes('true') }));
                                    break;
                                case 'menuHoverActive':
                                    this.layoutService.layoutState.update((state) => ({ ...state, menuHoverActive: preference.value?.toLowerCase().includes('true') }));
                                    break;
                                case 'staticMenuDesktopInactive':
                                    this.layoutService.layoutState.update((state) => ({ ...state, staticMenuDesktopInactive: preference.value?.toLowerCase().includes('true') }));
                                    break;
                                case 'overlayMenuActive':
                                    this.layoutService.layoutState.update((state) => ({ ...state, overlayMenuActive: preference.value?.toLowerCase().includes('true') }));
                                    break;
                                case 'configSidebarVisible':
                                    this.layoutService.layoutState.update((state) => ({ ...state, configSidebarVisible: preference.value?.toLowerCase().includes('true') }));
                                    break;
                                case 'staticMenuMobileActive':
                                    this.layoutService.layoutState.update((state) => ({ ...state, staticMenuMobileActive: preference.value?.toLowerCase().includes('true') }));
                                    break;
                            }
                        });
                    }
                }
            });
    }

    applyUpdate(): void {
        this.appUpdateService.activate();
    }

    @HostListener('window:unload', ['$event'])
    unloadHandler(event: any) {
        // Clear all the storage when leaves the app
        this.localStorageService.clear();
    }
}
