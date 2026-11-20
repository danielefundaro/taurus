import { Component, OnInit, ChangeDetectionStrategy } from '@angular/core';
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
                    // A page of size 0 is not a valid request: a new user has no preferences yet.
                    criteria.size = Math.max(count, 1);
                    criteria.page = 0;

                    return this.preferencesService.getAll(criteria).pipe(first());
                })
            )
            .subscribe({
                next: (result?: Page<Preferences>) => {
                    const preferences = result?.content ?? [];
                    // The server wins: its preferences replace the local copy of the user.
                    preferences.forEach((preference: Preferences) => this.localStorageService.setItem(preference.key, preference));
                    this.listLayoutService.hydrate(preferences);
                    this.layoutService.hydrate(preferences);
                }
            });
    }

    applyUpdate(): void {
        this.appUpdateService.activate();
    }
}
