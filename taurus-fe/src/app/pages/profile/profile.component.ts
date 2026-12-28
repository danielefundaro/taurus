import { ChangeDetectionStrategy, Component, inject, OnInit } from '@angular/core';
import Keycloak, { KeycloakProfile } from 'keycloak-js';
import { ToggleSwitchModule } from 'primeng/toggleswitch';
import { finalize, first } from 'rxjs';
import { fromApiDate, RoleLabelsMap, toLocalDate } from '../../constants';
import { ImportsModule } from '../../imports';
import { DetailPageBase } from '../_shared/detail-page.base';
import { ConfirmService, GuidedTourService, KeycloakService, NotificationPreferencesService, PushNotificationService, TenantFeatureService, ToastService, UsersService, withErrorSummary } from '../../service';
import { CalendarEventsTableComponent } from '../../components/calendar-events-table/calendar-events-table.component';
import { CalendarFeedPanelComponent } from '../../components/calendar-feed-panel/calendar-feed-panel.component';
import { SignatureMethodSettingsComponent } from '../../components/signature-method-settings/signature-method-settings.component';
import { OwnAttendanceStatisticsComponent } from '../../components/own-attendance-statistics/own-attendance-statistics.component';
import { OwnMembershipFeesComponent } from '../../components/own-membership-fees/own-membership-fees.component';
import { NotificationCategoryPreference, NotificationPreferences, NotificationPushMode, NotificationSource } from '../../module';

@Component({
    selector: 'app-profile',
    standalone: true,
    imports: [ImportsModule, ToggleSwitchModule, CalendarEventsTableComponent, CalendarFeedPanelComponent, SignatureMethodSettingsComponent, OwnAttendanceStatisticsComponent, OwnMembershipFeesComponent],
    templateUrl: './profile.component.html',
    styleUrl: './profile.component.scss',
    providers: [UsersService],
    changeDetection: ChangeDetectionStrategy.Eager
})
export class ProfileComponent extends DetailPageBase implements OnInit {
    private readonly keycloak = inject(Keycloak);
    /** Guida introduttiva: interruttore personale e stato del ruolo della sessione, salvati subito. */
    protected readonly guidedTour = inject(GuidedTourService);
    protected guidedTourAutoStart = true;
    protected savingGuidedTour = false;

    protected firstName: string = '';
    protected lastName: string = '';
    protected email: string = '';
    protected username: string = '';
    /** Data di nascita, conservata solo in Taurus: serve nei fogli di affidamento che il socio firma. */
    protected birthDate?: Date;
    protected readonly today = new Date();

    /** Notifiche: consenso del browser e promemoria predefinito degli eventi. */
    protected pushEnabled = false;
    protected pushBusy = false;
    protected notificationPreferences?: NotificationPreferences;
    protected pushPausedUntil?: Date;
    protected savingNotifications = false;
    private savedNotificationPreferences?: NotificationPreferences;

    protected readonly pushModes: { label: string; value: NotificationPushMode }[] = [
        { label: 'Nessuno', value: 'OFF' },
        { label: 'Immediato', value: 'IMMEDIATE' },
        { label: 'Riepilogo giornaliero', value: 'DAILY_DIGEST' }
    ];
    protected readonly previewModes = [
        { label: 'Privata', value: 'PRIVATE' },
        { label: 'Completa', value: 'FULL' }
    ];
    protected readonly minPushPause = new Date(Date.now() + 5 * 60 * 1000);
    protected readonly maxPushPause = new Date(Date.now() + 30 * 24 * 60 * 60 * 1000);
    protected readonly categoryLabels: Record<NotificationSource, string> = {
        CALENDAR: 'Calendario',
        INVENTORY: 'Inventario',
        FINANCE: 'Economia',
        CONTENT: 'Contenuti',
        IDENTITY: 'Utenti e accessi',
        TENANT: 'Organizzazione',
        GENERAL: 'Generali'
    };

    protected readonly reminderUnit = 'notifiche';
    protected readonly notificationPreferencesEnabled;
    protected readonly webPushRemindersEnabled;
    protected readonly calendarEnabled;
    protected readonly attendanceStatisticsEnabled;
    /** Le impostazioni della firma elettronica compaiono solo se il tenant ha la funzionalità. */
    protected readonly inventorySignatureEnabled;

    constructor(
        private readonly keycloakService: KeycloakService,
        private readonly usersService: UsersService,
        private readonly confirmService: ConfirmService,
        private readonly toastService: ToastService,
        private readonly pushNotificationService: PushNotificationService,
        private readonly notificationPreferencesService: NotificationPreferencesService,
        private readonly tenantFeatureService: TenantFeatureService
    ) {
        super();
        this.notificationPreferencesEnabled = tenantFeatureService.notificationPreferencesEnabled;
        this.webPushRemindersEnabled = tenantFeatureService.webPushRemindersEnabled;
        this.calendarEnabled = tenantFeatureService.calendarEnabled;
        this.attendanceStatisticsEnabled = tenantFeatureService.attendanceStatisticsEnabled;
        this.inventorySignatureEnabled = tenantFeatureService.inventorySignatureEnabled;
    }

    ngOnInit(): void {
        this.keycloakService.loadUserProfile().then((profile: KeycloakProfile) => {
            this.firstName = profile.firstName ?? '';
            this.lastName = profile.lastName ?? '';
            this.email = profile.email ?? '';
            this.username = profile.username ?? '';
        });
        this.usersService
            .getOwn()
            .pipe(first())
            .subscribe({
                next: (user) => (this.birthDate = fromApiDate(user.birthDate)),
                error: () => undefined
            });

        this.tenantFeatureService.refresh().subscribe({
            next: () => {
                if (this.notificationPreferencesEnabled()) this.loadNotificationPreferences();
            },
            error: () => undefined
        });
        this.guidedTour.load().subscribe((tour) => (this.guidedTourAutoStart = tour?.settings.autoStartEnabled ?? true));
    }

    protected get guidedTourStatus(): string {
        const tour = this.guidedTour.tour();
        const role = RoleLabelsMap.find((label) => label.code === tour?.role)?.name ?? '';
        const progress = tour?.progress;
        let status = 'non iniziata';
        if (progress?.status === 'IN_PROGRESS') status = 'in corso';
        else if (progress?.status === 'SKIPPED') status = 'saltata';
        else if (progress?.status === 'COMPLETED') status = progress.completedAt ? `completata il ${new Date(progress.completedAt).toLocaleDateString('it-IT', { day: '2-digit', month: '2-digit', year: 'numeric' })}` : 'completata';
        return `Stato per il ruolo ${role}: ${status}`;
    }

    /** Separato da «Salva preferenze»: l'interruttore si salva subito, come il consenso push del dispositivo. */
    protected onGuidedTourAutoStart(enabled: boolean): void {
        this.savingGuidedTour = true;
        this.guidedTour
            .saveAutoStart(enabled)
            .pipe(
                first(),
                finalize(() => (this.savingGuidedTour = false))
            )
            .subscribe({
                next: (tour) => (this.guidedTourAutoStart = tour.settings.autoStartEnabled),
                error: () => {
                    this.guidedTourAutoStart = !enabled;
                    this.guidedTour.reload();
                }
            });
    }

    /** Azzera lo stato del solo ruolo corrente, senza conferma: la guida resta sempre riapribile. */
    protected restartGuidedTour(): void {
        this.guidedTour
            .restart()
            .pipe(first())
            .subscribe({
                next: () => this.toastService.success('Guida ricominciata', 'La guida ripartirà dal benvenuto.'),
                error: () => undefined
            });
    }

    /** Le quote personali: soci con la funzionalità attiva, non gli utenti esterni (il backend li rifiuta). */
    protected get ownMembershipFeesVisible(): boolean {
        return !this.keycloakService.isUserExternal && this.tenantFeatureService.membershipFeesEnabled();
    }

    protected get calendarFeedVisible(): boolean {
        return (this.keycloakService.isUser || this.keycloakService.isUserExternal) && this.tenantFeatureService.externalCalendarFeedEnabled();
    }

    private loadNotificationPreferences(): void {
        this.pushNotificationService.refreshState().then((subscribed) => (this.pushEnabled = subscribed));
        this.notificationPreferencesService
            .getPreferences(withErrorSummary('Preferenze non disponibili'))
            .pipe(first())
            .subscribe({
                next: (value) => this.setNotificationPreferences(value),
                error: () => undefined
            });
    }

    protected get pushSupported(): boolean {
        return this.pushNotificationService.supported;
    }

    protected get pushDenied(): boolean {
        return this.pushNotificationService.permission === 'denied';
    }

    protected get pushHint(): string {
        if (!this.pushSupported) return 'Questo browser non supporta le notifiche push.';
        if (this.pushDenied) return 'Le notifiche sono bloccate nelle impostazioni del browser: sbloccale da lì per riattivarle.';
        return 'Il promemoria arriva anche ad applicazione chiusa, sui dispositivi su cui hai dato il consenso.';
    }

    protected get notificationPreferencesDirty(): boolean {
        return !!this.notificationPreferences && JSON.stringify(this.notificationPreferences) !== JSON.stringify(this.savedNotificationPreferences);
    }

    protected onPushToggle(enabled: boolean): void {
        if (this.pushBusy) return;
        this.pushBusy = true;
        const action = enabled ? this.pushNotificationService.requestPermissionAndSubscribe() : this.pushNotificationService.unsubscribe().then(() => false);

        Promise.resolve(action).then((result) => {
            this.pushBusy = false;
            this.pushEnabled = enabled ? result === true : false;
            if (enabled && !this.pushEnabled) {
                this.toastService.warn('Notifiche non attivate', 'Il browser non ha concesso il permesso di inviare notifiche.');
                return;
            }
            this.toastService.success('Notifiche aggiornate', this.pushEnabled ? 'Riceverai i promemoria degli eventi su questo dispositivo.' : 'Non riceverai più promemoria su questo dispositivo.');
        });
    }

    protected get usesDigest(): boolean {
        return this.notificationPreferences?.categories.some((category) => category.pushMode === 'DAILY_DIGEST') ?? false;
    }

    protected get digestInsideQuietHours(): boolean {
        const value = this.notificationPreferences;
        if (!value || !this.usesDigest || !value.quietHours.enabled) return false;
        const start = value.quietHours.start.slice(0, 5);
        const end = value.quietHours.end.slice(0, 5);
        const digest = value.digestLocalTime.slice(0, 5);
        return start < end ? digest >= start && digest < end : digest >= start || digest < end;
    }

    protected get notificationPreferencesInvalid(): boolean {
        const value = this.notificationPreferences;
        return (
            !value || !value.timeZone.trim() || value.defaultCalendarReminderMinutes < 0 || value.defaultCalendarReminderMinutes > 1440 || (value.quietHours.enabled && value.quietHours.start === value.quietHours.end) || this.digestInsideQuietHours
        );
    }

    protected notificationPreferenceChanged(): void {
        if (this.notificationPreferences) {
            this.notificationPreferences.pushPausedUntil = this.pushPausedUntil?.toISOString() ?? null;
        }
        this.setUnitDirty(this.reminderUnit, this.notificationPreferencesDirty);
    }

    protected categoryLabel(category: NotificationCategoryPreference): string {
        return this.categoryLabels[category.source] ?? category.source;
    }

    protected clearPushPause(): void {
        this.pushPausedUntil = undefined;
        this.notificationPreferenceChanged();
    }

    protected saveNotificationPreferences(): void {
        if (!this.notificationPreferences || this.notificationPreferencesInvalid) return;
        this.savingNotifications = true;
        this.notificationPreferencesService
            .savePreferences(this.notificationPreferences, withErrorSummary('Salvataggio non riuscito'))
            .pipe(first())
            .subscribe({
                next: (value) => {
                    this.setNotificationPreferences(value);
                    this.savingNotifications = false;
                    this.setUnitDirty(this.reminderUnit, false);
                    this.toastService.success('Preferenze aggiornate', 'Le nuove regole verranno applicate alle prossime notifiche.');
                },
                error: () => (this.savingNotifications = false)
            });
    }

    private setNotificationPreferences(value: NotificationPreferences): void {
        value.quietHours.start = value.quietHours.start.slice(0, 5);
        value.quietHours.end = value.quietHours.end.slice(0, 5);
        value.digestLocalTime = value.digestLocalTime.slice(0, 5);
        this.notificationPreferences = this.clonePreferences(value);
        this.savedNotificationPreferences = this.clonePreferences(value);
        this.pushPausedUntil = value.pushPausedUntil ? new Date(value.pushPausedUntil) : undefined;
    }

    private clonePreferences(value: NotificationPreferences): NotificationPreferences {
        return JSON.parse(JSON.stringify(value)) as NotificationPreferences;
    }

    protected saveProfile(): void {
        this.saving = true;
        this.usersService
            .partialUpdateOwn({
                name: this.firstName,
                lastName: this.lastName,
                email: this.email,
                birthDate: toLocalDate(this.birthDate)
            })
            .pipe(first())
            .subscribe({
                next: () => {
                    this.saving = false;
                    this.isDirty = false;
                    this.toastService.success('Profilo aggiornato', 'Le modifiche sono state salvate con successo.');
                },
                error: () => {
                    this.saving = false;
                }
            });
    }

    protected changePassword(): void {
        this.keycloak.login({ action: 'UPDATE_PASSWORD' });
    }

    protected configureOTP(): void {
        this.keycloak.login({ action: 'CONFIGURE_TOTP' });
    }

    protected logout(): void {
        this.confirmService.confirmReversible({
            title: 'Esci da Taurus',
            consequence: 'La sessione corrente verrà terminata.',
            actionLabel: 'Esci',
            accept: () => this.keycloakService.logout()
        });
    }

    protected confirmDeleteAccount(): void {
        this.confirmService.confirmReversible({
            title: 'Disattiva account',
            consequence: 'Non potrai più accedere finché l’account non verrà riattivato.',
            actionLabel: 'Disattiva',
            accept: () => this.deleteAccount()
        });
    }

    protected confirmGdprDeletion(): void {
        this.confirmService.confirmDestructive({
            title: 'Cancellazione definitiva GDPR',
            consequence: 'L’account e i dati personali verranno eliminati fisicamente e non potranno essere recuperati.',
            actionLabel: 'Elimina definitivamente',
            accept: () => this.deleteAccountForGdpr()
        });
    }

    private deleteAccount(): void {
        this.usersService
            .deleteOwn(withErrorSummary('Eliminazione non riuscita'))
            .pipe(first())
            .subscribe({
                next: () => this.keycloakService.logout(),
                error: () => undefined
            });
    }

    private deleteAccountForGdpr(): void {
        this.usersService
            .deleteOwnForGdpr(withErrorSummary('Cancellazione non riuscita'))
            .pipe(first())
            .subscribe({
                next: () => this.keycloakService.logout(),
                error: () => undefined
            });
    }
}
