import { Component, OnInit, ChangeDetectionStrategy } from '@angular/core';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { SelectItem } from 'primeng/api';
import { DialogService } from 'primeng/dynamicdialog';
import { delay, finalize, first, forkJoin } from 'rxjs';
import { RoleEnums, StateEnums } from '../../constants';
import { AddFilesDialogComponent } from '../../dialogs/add-files-dialog/add-files-dialog.component';
import { AddTracksDialogComponent } from '../../dialogs/add-tracks-dialog/add-tracks-dialog.component';
import { ImportsModule } from '../../imports';
import { DashboardTrackAttention, Page, TrackUploadJob, Tracks, TracksCriteria } from '../../module';
import { LongFilter, StringFilter } from '../../module/criteria/filter';
import { ConfirmService, ListLayout, ListLayoutService, OperationalDashboardService, PrinterService, ToastService, TracksService } from '../../service';
import { ListPageBase } from '../_shared/list-page.base';

@Component({
    selector: 'app-tracks',
    imports: [RouterModule, ImportsModule],
    templateUrl: './tracks.component.html',
    styleUrl: './tracks.component.scss',
    changeDetection: ChangeDetectionStrategy.Eager,
    providers: [TracksService, DialogService]
})
export class TracksComponent extends ListPageBase implements OnInit {
    protected sortOptions!: SelectItem[];
    protected layout: ListLayout = 'list';
    protected tracks: Tracks[];
    protected selectedTracks: Tracks[] = [];
    protected readonly RolesEnum: typeof RoleEnums = RoleEnums;
    protected readonly StateEnum: typeof StateEnums = StateEnums;
    /** Aperto dalla riga dei caricamenti non riusciti: l'elenco mostra solo i brani che la riga conta. */
    protected attention?: DashboardTrackAttention;
    /** I brani della riga, dal fallimento più recente: si paginano qui per conservarne l'ordine. */
    private attentionTrackIds?: number[];

    constructor(
        private readonly tracksService: TracksService,
        private readonly printerService: PrinterService,
        private readonly toastService: ToastService,
        private readonly dialogService: DialogService,
        private readonly confirmService: ConfirmService,
        private readonly listLayoutService: ListLayoutService,
        private readonly router: Router,
        private readonly route: ActivatedRoute,
        private readonly operationalDashboardService: OperationalDashboardService
    ) {
        super();
        this.tracks = [];
    }

    ngOnInit() {
        this.initializeListState('tracks');
        if (this.route.snapshot.queryParamMap.get('attention') === 'upload-failed') this.attention = 'upload-failed';
        this.sortOptions = [
            { label: 'Nome A-Z', value: 'name' },
            { label: 'Nome Z-A', value: '!name' }
        ];
        this.listLayoutService.observe('tracks', (value) => (this.layout = value));
    }

    protected onLayoutChange(value: ListLayout): void {
        this.layout = value;
        this.listLayoutService.set('tracks', value);
    }

    public addNewFile(): void {
        const dynamicDialogRef = this.dialogService.open(AddFilesDialogComponent, {
            header: 'Aggiungi traccia',
            closable: false,
            showHeader: false,
            draggable: true,
            resizable: true,
            modal: true,
            width: '40rem',
            breakpoints: { '767px': 'calc(100vw - 2rem)' }
        });

        dynamicDialogRef?.onClose.pipe(first()).subscribe((result?: TrackUploadJob) => {
            if (result) {
                this.toastService.success('PDF ricevuto', 'La nuova traccia è in elaborazione.');
                this.router.navigate(['/tracks', result.trackId]);
            }
        });
    }

    public addNew(): void {
        const dynamicDialogRef = this.dialogService.open(AddTracksDialogComponent, {
            header: 'Aggiungi traccia',
            closable: false,
            showHeader: false,
            draggable: true,
            resizable: true,
            modal: true,
            width: '40rem',
            breakpoints: { '767px': 'calc(100vw - 2rem)' }
        });

        dynamicDialogRef?.onClose.pipe(first()).subscribe((result: Tracks) => {
            if (result) {
                this.tracksService
                    .create(result)
                    .pipe(delay(1000), first())
                    .subscribe({
                        next: (track: Tracks) => {
                            this.toastService.success('Traccia aggiunta', 'La nuova traccia è disponibile nell’elenco.');
                            this.loadElements(this.searchTerm);
                        }
                    });
            }
        });
    }

    public deleteElement(track: Tracks): void {
        this.confirmService.confirmDestructive({
            title: 'Elimina traccia',
            consequence: 'La traccia verrà eliminata definitivamente.',
            actionLabel: 'Elimina',
            accept: () => {
                this.tracksService
                    .delete(track.id)
                    .pipe(delay(1000), first())
                    .subscribe({
                        next: (value: any) => {
                            this.toastService.success('Traccia eliminata', 'La traccia non è più visibile.');
                            this.loadElements(this.searchTerm);
                        }
                    });
            }
        });
    }

    protected visibleTypes(track: Tracks): string[] {
        return (track.type ?? []).slice(0, 3);
    }

    protected hiddenTypes(track: Tracks): number {
        return Math.max((track.type?.length ?? 0) - 3, 0);
    }

    public preview(track: Tracks): void {
        this.printerService.preview(track);
    }

    protected isSelected(item: Tracks): boolean {
        return this.selectedTracks.some((s) => s.id === item.id);
    }

    protected isAllSelected(items: Tracks[]): boolean {
        return items.length > 0 && items.every((item) => this.isSelected(item));
    }

    protected toggleSelection(item: Tracks): void {
        if (this.isSelected(item)) {
            this.selectedTracks = this.selectedTracks.filter((s) => s.id !== item.id);
        } else {
            this.selectedTracks = [...this.selectedTracks, item];
        }
    }

    protected toggleSelectAll(items: Tracks[]): void {
        if (this.isAllSelected(items)) {
            this.selectedTracks = this.selectedTracks.filter((s) => !items.some((item) => item.id === s.id));
        } else {
            const notYetSelected = items.filter((item) => !this.isSelected(item));
            this.selectedTracks = [...this.selectedTracks, ...notYetSelected];
        }
    }

    protected deleteSelectedElements(): void {
        const count = this.selectedTracks.length;
        this.confirmService.confirmDestructive({
            title: 'Elimina tracce selezionate',
            consequence: `Le ${count} tracce selezionate verranno eliminate definitivamente.`,
            actionLabel: 'Elimina',
            accept: () => {
                forkJoin(this.selectedTracks.map((item) => this.tracksService.delete(item.id)))
                    .pipe(delay(1000), first())
                    .subscribe({
                        next: () => {
                            this.selectedTracks = [];
                            this.toastService.success('Tracce eliminate', `${count} tracce non sono più visibili.`);
                            this.loadElements(this.searchTerm);
                        }
                    });
            }
        });
    }

    /** Toglie il filtro della dashboard e torna all'elenco completo, con la ricerca invariata. */
    protected clearAttention(): void {
        this.attention = undefined;
        this.attentionTrackIds = undefined;
        void this.router.navigate([], { relativeTo: this.route, queryParams: { attention: null }, queryParamsHandling: 'merge', replaceUrl: true });
        this.dataViewLazyLoadEvent = { ...this.dataViewLazyLoadEvent, first: 0 };
        this.loadElements(this.searchTerm);
    }

    protected loadElements(search?: string): void {
        if (this.attention) {
            // La pagina si legge ora: onLazyLoad riporta l'evento ai valori iniziali appena questo metodo ritorna.
            this.loadAttentionTracks(this.attention, search, this.pageIndex, this.pageSize);
            return;
        }
        this.loading = true;
        this.selectedTracks = [];
        const tracksCriteria: TracksCriteria = new TracksCriteria();
        tracksCriteria.page = this.pageIndex;
        tracksCriteria.size = this.pageSize;
        tracksCriteria.sort = this.sortCriteria;

        if (search) {
            tracksCriteria.name = new StringFilter();
            tracksCriteria.name.contains = search;
        }

        this.tracksService
            .getAll(tracksCriteria)
            .pipe(
                first(),
                finalize(() => (this.loading = false))
            )
            .subscribe({
                next: (value: Page<Tracks>) => {
                    this.tracks = value.content;
                    this.totalRecords = value.totalElements;
                }
            });
    }

    /**
     * I brani della riga dei caricamenti non riusciti, nell'ordine della riga: dal fallimento più recente. Sono pochi,
     * quindi si leggono in una richiesta e si paginano qui; la ricerca per nome resta del server.
     */
    private loadAttentionTracks(attention: DashboardTrackAttention, search: string | undefined, pageIndex: number, pageSize: number): void {
        if (!this.attentionTrackIds) {
            this.loading = true;
            // Niente finalize qui: la lettura dei brani che segue tiene acceso l'indicatore fino alla fine.
            this.operationalDashboardService
                .getAttentionTracks(attention)
                .pipe(first())
                .subscribe({
                    next: (ids) => {
                        this.attentionTrackIds = ids;
                        this.loadAttentionTracks(attention, search, pageIndex, pageSize);
                    },
                    error: () => (this.loading = false)
                });
            return;
        }
        this.selectedTracks = [];
        const ids = this.attentionTrackIds;
        if (ids.length === 0) {
            // Un filtro "in" vuoto non filtra: senza brani da mostrare non si interroga il server.
            this.tracks = [];
            this.totalRecords = 0;
            this.loading = false;
            return;
        }
        this.loading = true;
        const tracksCriteria = new TracksCriteria();
        tracksCriteria.page = 0;
        tracksCriteria.size = ids.length;
        tracksCriteria.id = new LongFilter();
        tracksCriteria.id.in = ids;
        if (search) {
            tracksCriteria.name = new StringFilter();
            tracksCriteria.name.contains = search;
        }
        this.tracksService
            .getAll(tracksCriteria)
            .pipe(
                first(),
                finalize(() => (this.loading = false))
            )
            .subscribe({
                next: (value: Page<Tracks>) => {
                    const ordered = [...value.content].sort((a, b) => ids.indexOf(a.id) - ids.indexOf(b.id));
                    this.totalRecords = ordered.length;
                    this.tracks = ordered.slice(pageIndex * pageSize, (pageIndex + 1) * pageSize);
                }
            });
    }
}
