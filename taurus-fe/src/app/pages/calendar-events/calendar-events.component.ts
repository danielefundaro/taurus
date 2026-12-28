import { ChangeDetectionStrategy, Component, OnInit, ViewChild } from '@angular/core';
import { ActivatedRoute, RouterModule } from '@angular/router';
import { SelectItem } from 'primeng/api';
import { DialogService } from 'primeng/dynamicdialog';
import { Popover } from 'primeng/popover';
import { delay, finalize, first, forkJoin, Observable } from 'rxjs';
import { RoleEnums, StateLabelsMap } from '../../constants';
import { AddCalendarEventsDialogComponent } from '../../dialogs/add-calendar-events-dialog/add-calendar-events-dialog.component';
import { ImportsModule } from '../../imports';
import { CalendarEventDialogResult, CalendarEvents, CalendarEventSeries, CalendarEventsCriteria, DashboardCalendarAttention, Page } from '../../module';
import { DateFilter, LongFilter, StringFilter } from '../../module/criteria/filter';
import {
    CalendarEventSeriesService,
    CalendarEventsService,
    ConfirmService,
    KeycloakService,
    ListLayout,
    ListLayoutService,
    OperationalDashboardService,
    TenantFeatureService,
    ToastService,
    UsersService
} from '../../service';
import { ListPageBase } from '../_shared/list-page.base';
import { convocationTag, ConvocationTag } from './convocation-tag';

type CalendarAttention = 'my-missing-availability' | DashboardCalendarAttention;

const ATTENTION_DETAILS: Record<CalendarAttention, string> = {
    'my-missing-availability': 'Sono mostrati gli eventi futuri a cui devi ancora rispondere.',
    'missing-availability': 'Sono mostrati gli eventi futuri con almeno una risposta attesa mancante.',
    'staffing-incomplete': 'Sono mostrati gli eventi futuri in cui i disponibili non coprono l’organico richiesto.',
    'event-preparation': 'Sono mostrati gli eventi con la preparazione bloccata o da verificare: gli stessi contati dalla dashboard.',
    'event-follow-up': 'Sono mostrati gli eventi conclusi con le attività successive ancora da completare.'
};

interface CalendarDay {
    date: Date;
    isCurrentMonth: boolean;
    isToday: boolean;
    isFuture: boolean;
    events: CalendarEvents[];
}

@Component({
    selector: 'app-calendar-events',
    imports: [RouterModule, ImportsModule],
    templateUrl: './calendar-events.component.html',
    styleUrl: './calendar-events.component.scss',
    providers: [CalendarEventsService, CalendarEventSeriesService, DialogService],
    changeDetection: ChangeDetectionStrategy.Eager
})
export class CalendarEventsComponent extends ListPageBase implements OnInit {
    protected sortOptions!: SelectItem[];
    protected layout: ListLayout = 'list';
    protected events: CalendarEvents[] = [];
    protected selectedEvents: CalendarEvents[] = [];
    protected readonly RolesEnum: typeof RoleEnums = RoleEnums;
    protected attention?: CalendarAttention;
    /** «Solo le mie convocazioni»: gli eventi per cui chi legge è atteso. */
    protected convokedOnly = false;
    protected readonly eventConvocationsEnabled;
    private ownUserId?: number;
    private attentionEventIds?: number[];
    private attentionContextReady = false;
    private attentionContextLoading = false;

    // Calendar (grid) mode state
    protected currentMonth: Date = new Date();
    protected calendarDays: CalendarDay[] = [];

    @ViewChild('monthPicker') private readonly monthPickerRef?: Popover;
    protected readonly DAY_LABELS = ['Lun', 'Mar', 'Mer', 'Gio', 'Ven', 'Sab', 'Dom'];
    protected readonly MONTH_LABELS = ['Gennaio', 'Febbraio', 'Marzo', 'Aprile', 'Maggio', 'Giugno', 'Luglio', 'Agosto', 'Settembre', 'Ottobre', 'Novembre', 'Dicembre'];

    constructor(
        private readonly calendarEventsService: CalendarEventsService,
        private readonly calendarEventSeriesService: CalendarEventSeriesService,
        private readonly toastService: ToastService,
        private readonly dialogService: DialogService,
        private readonly confirmService: ConfirmService,
        private readonly listLayoutService: ListLayoutService,
        private readonly route: ActivatedRoute,
        private readonly usersService: UsersService,
        private readonly keycloakService: KeycloakService,
        private readonly operationalDashboardService: OperationalDashboardService,
        tenantFeatureService: TenantFeatureService
    ) {
        super();
        this.eventConvocationsEnabled = tenantFeatureService.eventConvocationsEnabled;
        this.dataViewLazyLoadEvent = { first: 0, rows: 12, sortField: 'startDate', sortOrder: 1 };
    }

    ngOnInit(): void {
        this.initializeListState('calendar-events');
        const attention = this.route.snapshot.queryParamMap.get('attention');
        if (attention && Object.keys(ATTENTION_DETAILS).includes(attention)) {
            // Gli eventi con risposte altrui mancanti li conta il server per i gestori: agli altri restano le proprie.
            this.attention = attention === 'missing-availability' && !this.keycloakService.isTenantManager ? 'my-missing-availability' : (attention as CalendarAttention);
        }
        this.sortOptions = [
            { label: 'Data ↑', value: 'startDate' },
            { label: 'Data ↓', value: '!startDate' },
            { label: 'Nome A-Z', value: 'name' },
            { label: 'Nome Z-A', value: '!name' }
        ];
        this.listLayoutService.observe('calendar', (value) => this.applyLayout(this.attention ? 'list' : value));
    }

    protected get attentionDetail(): string {
        return this.attention ? ATTENTION_DETAILS[this.attention] : '';
    }

    protected onLayoutChange(value: ListLayout): void {
        this.applyLayout(value);
        this.listLayoutService.set('calendar', this.layout);
    }

    /** «Convocato · Clarinetto» o «Non convocato», per chi partecipa agli eventi. */
    protected convocation(event: CalendarEvents): ConvocationTag | undefined {
        return convocationTag(event, this.keycloakService.isUser || this.keycloakService.isUserExternal);
    }

    protected onConvokedOnlyChange(value: boolean): void {
        this.convokedOnly = value;
        if (this.layout === 'grid') {
            this.loadCalendarMonth();
            return;
        }
        this.dataViewLazyLoadEvent.first = 0;
        this.loadElements(this.searchTerm);
    }

    protected get emptyHeading(): string {
        if (this.searchTerm) return 'Nessun risultato';
        if (this.attention) return 'Nessun evento da seguire';
        return this.convokedOnly ? 'Nessuna convocazione' : 'Nessun evento';
    }

    protected get emptyMessage(): string {
        if (this.searchTerm) return 'Prova a modificare o azzerare la ricerca.';
        if (this.attention) return 'Nel frattempo la situazione è cambiata: non c’è altro da fare qui.';
        if (this.convokedOnly) return 'Nessun evento attende una tua risposta o la tua presenza.';
        return this.keycloakService.isTenantManager ? 'Crea il primo evento per iniziare.' : 'Qui compariranno gli eventi dell’associazione.';
    }

    protected get emptyActionLabel(): string | undefined {
        if (this.searchTerm) return 'Azzera ricerca';
        if (this.attention) return undefined;
        if (this.convokedOnly) return 'Mostra tutti gli eventi';
        return this.keycloakService.isTenantManager ? 'Nuovo evento' : undefined;
    }

    protected onEmptyAction(): void {
        if (this.searchTerm) this.onSearchChange('');
        else if (this.convokedOnly) this.onConvokedOnlyChange(false);
        else this.addNew();
    }

    protected visibleDayEvents(day: CalendarDay): CalendarEvents[] {
        return day.events.slice(0, 3);
    }

    protected hiddenDayEvents(day: CalendarDay): number {
        return Math.max(day.events.length - 3, 0);
    }

    private applyLayout(value: ListLayout): void {
        this.layout = value;
        if (this.layout === 'grid') {
            this.loadCalendarMonth();
        }
    }

    protected goToToday(): void {
        this.currentMonth = new Date();
        this.loadCalendarMonth();
    }

    protected onMonthSelected(): void {
        this.loadCalendarMonth();
        this.monthPickerRef?.hide();
    }

    protected prevMonth(): void {
        this.currentMonth = new Date(this.currentMonth.getFullYear(), this.currentMonth.getMonth() - 1, 1);
        this.loadCalendarMonth();
    }

    protected nextMonth(): void {
        this.currentMonth = new Date(this.currentMonth.getFullYear(), this.currentMonth.getMonth() + 1, 1);
        this.loadCalendarMonth();
    }

    protected get currentMonthLabel(): string {
        return `${this.MONTH_LABELS[this.currentMonth.getMonth()]} ${this.currentMonth.getFullYear()}`;
    }

    protected addNew(): void {
        this.openDialog();
    }

    protected openCreateOnDate(date: Date): void {
        this.openDialog({ startDate: date });
    }

    private openDialog(data?: { startDate?: Date }): void {
        const ref = this.dialogService.open(AddCalendarEventsDialogComponent, {
            header: 'Aggiungi evento',
            closable: false,
            showHeader: false,
            draggable: true,
            resizable: true,
            modal: true,
            width: '40rem',
            breakpoints: { '767px': 'calc(100vw - 2rem)' },
            data
        });

        ref?.onClose.pipe(first()).subscribe((result: CalendarEventDialogResult) => {
            if (result?.event || result?.series) {
                const creation: Observable<unknown> = result.series ? this.calendarEventSeriesService.create(result.series) : this.calendarEventsService.create(result.event!);
                creation.pipe(delay(1000), first()).subscribe({
                    next: (created) => {
                        // Creazione ripetuta dopo un timeout: la serie era già stata creata, e lo diciamo.
                        const replayed = result.series ? ((created as CalendarEventSeries)?.replayed ?? false) : false;
                        if (replayed) {
                            this.toastService.success('Serie di eventi già creata', 'La richiesta precedente era andata a buon fine: il calendario è aggiornato.');
                        } else {
                            this.toastService.success(result.series ? 'Serie di eventi aggiunta' : 'Evento aggiunto', 'Il calendario è stato aggiornato.');
                        }
                        if (this.layout === 'grid') {
                            this.loadCalendarMonth();
                        } else {
                            this.loadElements(this.searchTerm);
                        }
                    }
                });
            }
        });
    }

    protected deleteElement(event: CalendarEvents): void {
        this.confirmService.confirmDestructive({
            title: 'Elimina evento',
            consequence: 'L’evento verrà eliminato definitivamente.',
            actionLabel: 'Elimina',
            accept: () => {
                this.calendarEventsService
                    .delete(event.id)
                    .pipe(delay(1000), first())
                    .subscribe({
                        next: () => {
                            this.toastService.success('Evento eliminato', 'L’evento non è più visibile nel calendario.');
                            if (this.layout === 'grid') {
                                this.loadCalendarMonth();
                            } else {
                                this.loadElements(this.searchTerm);
                            }
                        }
                    });
            }
        });
    }

    protected isSelected(item: CalendarEvents): boolean {
        return this.selectedEvents.some((s) => s.id === item.id);
    }

    protected isAllSelected(items: CalendarEvents[]): boolean {
        return items.length > 0 && items.every((item) => this.isSelected(item));
    }

    protected toggleSelection(item: CalendarEvents): void {
        if (this.isSelected(item)) {
            this.selectedEvents = this.selectedEvents.filter((s) => s.id !== item.id);
        } else {
            this.selectedEvents = [...this.selectedEvents, item];
        }
    }

    protected toggleSelectAll(items: CalendarEvents[]): void {
        if (this.isAllSelected(items)) {
            this.selectedEvents = this.selectedEvents.filter((s) => !items.some((item) => item.id === s.id));
        } else {
            const notYetSelected = items.filter((item) => !this.isSelected(item));
            this.selectedEvents = [...this.selectedEvents, ...notYetSelected];
        }
    }

    protected deleteSelectedElements(): void {
        const count = this.selectedEvents.length;
        this.confirmService.confirmDestructive({
            title: 'Elimina eventi selezionati',
            consequence: `I ${count} eventi selezionati verranno eliminati definitivamente.`,
            actionLabel: 'Elimina',
            accept: () => {
                forkJoin(this.selectedEvents.map((item) => this.calendarEventsService.delete(item.id)))
                    .pipe(delay(1000), first())
                    .subscribe({
                        next: () => {
                            this.selectedEvents = [];
                            this.toastService.success('Eventi eliminati', `${count} eventi non sono più visibili nel calendario.`);
                            if (this.layout === 'grid') {
                                this.loadCalendarMonth();
                            } else {
                                this.loadElements(this.searchTerm);
                            }
                        }
                    });
            }
        });
    }

    protected getStateLabel(state: string): string {
        const stateLabel = StateLabelsMap.find((s) => s.code === state);
        return stateLabel ? stateLabel.name : state;
    }

    protected loadElements(search?: string): void {
        if (this.attention && this.attention !== 'my-missing-availability') {
            this.loadAttentionEvents(this.attention, search);
            return;
        }
        if (this.attention && !this.attentionContextReady) {
            this.loadAttentionContext();
            return;
        }
        this.loading = true;
        this.selectedEvents = [];
        const criteria = new CalendarEventsCriteria();
        criteria.page = this.attention ? 0 : this.pageIndex;
        criteria.size = this.attention ? 500 : this.pageSize;
        criteria.sort = this.sortCriteria;

        if (search) {
            criteria.name = new StringFilter();
            criteria.name.contains = search;
        }
        if (this.convokedOnly && !this.attention) criteria.convokedOnly = true;
        if (this.attention) {
            const now = new Date();
            criteria.startDate = new DateFilter();
            criteria.startDate.greaterThanOrEqual = now;
            criteria.startDate.lessThanOrEqual = new Date(now.getTime() + 14 * 24 * 60 * 60 * 1000);
        }

        this.calendarEventsService
            .getAll(criteria)
            .pipe(
                first(),
                finalize(() => (this.loading = false))
            )
            .subscribe({
                next: (value: Page<CalendarEvents>) => {
                    const filtered = this.attention ? value.content.filter((event) => this.matchesAttention(event)) : value.content;
                    this.totalRecords = this.attention ? filtered.length : value.totalElements;
                    this.events = this.attention ? filtered.slice(this.pageIndex * this.pageSize, (this.pageIndex + 1) * this.pageSize) : filtered;
                }
            });
    }

    /**
     * Le righe dei gestori hanno criteri che il client non può ricalcolare, come chi è atteso e l'organico coperto: il
     * server restituisce gli eventi che ha contato e l'elenco li pagina come ogni altra ricerca.
     */
    private loadAttentionEvents(attention: DashboardCalendarAttention, search?: string): void {
        if (!this.attentionEventIds) {
            if (this.attentionContextLoading) return;
            this.attentionContextLoading = true;
            this.loading = true;
            this.operationalDashboardService
                .getAttentionEvents(attention)
                .pipe(
                    first(),
                    finalize(() => {
                        this.attentionContextLoading = false;
                        this.loading = false;
                    })
                )
                .subscribe({
                    next: (ids) => {
                        this.attentionEventIds = ids;
                        this.loadAttentionEvents(attention, search);
                    }
                });
            return;
        }
        this.selectedEvents = [];
        if (this.attentionEventIds.length === 0) {
            // Un filtro "in" vuoto non filtra: senza eventi da mostrare non si interroga il server.
            this.events = [];
            this.totalRecords = 0;
            return;
        }
        this.loading = true;
        const criteria = new CalendarEventsCriteria();
        criteria.page = this.pageIndex;
        criteria.size = this.pageSize;
        criteria.sort = this.sortCriteria;
        criteria.id = new LongFilter();
        criteria.id.in = this.attentionEventIds;
        if (search) {
            criteria.name = new StringFilter();
            criteria.name.contains = search;
        }
        this.calendarEventsService
            .getAll(criteria)
            .pipe(
                first(),
                finalize(() => (this.loading = false))
            )
            .subscribe({
                next: (value: Page<CalendarEvents>) => {
                    this.totalRecords = value.totalElements;
                    this.events = value.content;
                }
            });
    }

    /** Per le proprie risposte basta sapere chi legge. */
    private loadAttentionContext(): void {
        if (this.attentionContextLoading) return;
        this.attentionContextLoading = true;
        const finish = (userId?: number) => {
            this.ownUserId = userId;
            this.attentionContextReady = true;
            this.attentionContextLoading = false;
            this.loadElements(this.searchTerm);
        };
        this.usersService
            .getOwn()
            .pipe(first())
            .subscribe({ next: (user) => finish(user.id), error: () => finish() });
    }

    /** Gli eventi a cui chi legge è atteso e non ha ancora risposto. */
    private matchesAttention(event: CalendarEvents): boolean {
        if (event.state !== 'COMPLETE' && event.state !== 'PUBLIC') return false;
        if (event.expectedToRespond === false || !this.ownUserId) return false;
        return ![...(event.availableUsers ?? []), ...(event.unavailableUsers ?? [])].some((user) => user.index === this.ownUserId);
    }

    private loadCalendarMonth(): void {
        this.loading = true;
        const year = this.currentMonth.getFullYear();
        const month = this.currentMonth.getMonth();

        this.buildCalendarDays(year, month, []);

        const criteria = new CalendarEventsCriteria();
        criteria.page = 0;
        criteria.size = 500;
        criteria.sort = ['startDate,asc'];
        if (this.convokedOnly) criteria.convokedOnly = true;
        // Fetch events that overlap with the current month:
        // event starts before or on the last day of the month AND ends on or after the first day
        criteria.startDate = new DateFilter();
        criteria.startDate.lessThanOrEqual = new Date(year, month + 1, 0, 23, 59, 59);
        criteria.endDate = new DateFilter();
        criteria.endDate.greaterThanOrEqual = new Date(year, month, 1);

        this.calendarEventsService
            .getAll(criteria)
            .pipe(
                first(),
                finalize(() => (this.loading = false))
            )
            .subscribe({
                next: (page: Page<CalendarEvents>) => {
                    this.buildCalendarDays(year, month, page.content);
                }
            });
    }

    private buildCalendarDays(year: number, month: number, events: CalendarEvents[]): void {
        const today = new Date();
        const todayKey = this.toDateKey(today);
        const todayTime = new Date(today.getFullYear(), today.getMonth(), today.getDate()).getTime();

        const eventsByDay = new Map<string, CalendarEvents[]>();
        events.forEach((event) => {
            if (event.startDate) {
                const start = new Date(event.startDate);
                start.setHours(0, 0, 0, 0);
                const end = event.endDate ? new Date(event.endDate) : new Date(start);
                end.setHours(0, 0, 0, 0);

                const cur = new Date(start);
                while (cur <= end) {
                    const key = this.toDateKey(cur);
                    if (!eventsByDay.has(key)) eventsByDay.set(key, []);
                    eventsByDay.get(key)!.push(event);
                    cur.setDate(cur.getDate() + 1);
                }
            }
        });

        const firstDayOfMonth = new Date(year, month, 1);
        const lastDayOfMonth = new Date(year, month + 1, 0);

        // Day of week for first day (0=Sun → treat as 6 for Mon-first grid)
        let startOffset = firstDayOfMonth.getDay() - 1;
        if (startOffset < 0) startOffset = 6;

        const days: CalendarDay[] = [];

        // Previous month padding
        const prevMonthLast = new Date(year, month, 0).getDate();
        for (let i = startOffset - 1; i >= 0; i--) {
            const date = new Date(year, month - 1, prevMonthLast - i);
            days.push({ date, isCurrentMonth: false, isToday: false, isFuture: false, events: [] });
        }

        // Current month
        for (let d = 1; d <= lastDayOfMonth.getDate(); d++) {
            const date = new Date(year, month, d);
            const key = this.toDateKey(date);
            days.push({
                date,
                isCurrentMonth: true,
                isToday: key === todayKey,
                isFuture: date.getTime() > todayTime,
                events: eventsByDay.get(key) ?? []
            });
        }

        // Next month padding (fill to 42 = 6 rows × 7 cols)
        const remaining = 42 - days.length;
        for (let i = 1; i <= remaining; i++) {
            const date = new Date(year, month + 1, i);
            days.push({ date, isCurrentMonth: false, isToday: false, isFuture: false, events: [] });
        }

        this.calendarDays = days;
    }

    private toDateKey(date: Date): string {
        return `${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`;
    }
}
