import { Component, ElementRef, OnInit, ChangeDetectionStrategy, ViewChild } from '@angular/core';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { SelectItem } from 'primeng/api';
import { DialogService } from 'primeng/dynamicdialog';
import { first, forkJoin } from 'rxjs';
import { AddInventoryDialogComponent } from '../../dialogs/add-inventory-dialog/add-inventory-dialog.component';
import { InventoryLabelDialogComponent } from '../../dialogs/inventory-label-dialog/inventory-label-dialog.component';
import { InventoryExpirationBadgeComponent } from '../../components/inventory-expiration-badge/inventory-expiration-badge.component';
import { OwnLoanSheetsComponent } from '../../components/own-loan-sheets/own-loan-sheets.component';
import { OwnSignatureActsComponent } from '../../components/own-signature-acts/own-signature-acts.component';
import { SignatureCodeDialogComponent, SignatureCodeDialogData, SignatureCodeDialogResult } from '../../dialogs/signature-code-dialog/signature-code-dialog.component';
import { inventoryAssignmentStatusLabel, inventoryDecisionLabel } from '../../constants';
import { ImportsModule } from '../../imports';
import { InventoryAssignmentScope, InventoryAssignmentSummary, InventoryCondition, InventoryErasureRequest, InventoryItem, InventoryLabelRequest, Page } from '../../module';
import { ConfirmService, InventoryService, KeycloakService, ListLayout, ListLayoutService, SignatureService, TenantFeatureService, ToastService, UserInventoryService } from '../../service';
import { ListPageBase } from '../_shared/list-page.base';

type InventoryViewMode = 'TENANT' | 'MINE';

/** Prese visione firmabili con un solo codice, come il limite predefinito del backend. */
const MAX_SIGNED_DECISIONS = 50;

@Component({
    selector: 'app-inventory',
    standalone: true,
    imports: [RouterModule, ImportsModule, InventoryExpirationBadgeComponent, OwnLoanSheetsComponent, OwnSignatureActsComponent],
    templateUrl: './inventory.component.html',
    changeDetection: ChangeDetectionStrategy.Eager,
    providers: [DialogService]
})
export class InventoryComponent extends ListPageBase implements OnInit {
    protected items: InventoryItem[] = [];
    protected selectedItems: InventoryItem[] = [];
    protected assignments: InventoryAssignmentSummary[] = [];
    protected selectedAssignments: InventoryAssignmentSummary[] = [];
    protected signatureEnabled = false;
    protected readonly maxSignedDecisions = MAX_SIGNED_DECISIONS;
    protected erasureRequests: InventoryErasureRequest[] = [];
    protected layout: ListLayout = 'list';
    protected readonly viewOptions = [
        { label: 'Inventario', value: 'TENANT' },
        { label: 'I miei oggetti', value: 'MINE' }
    ];
    protected readonly scopeOptions = [
        { label: 'In possesso', value: 'POSSESSED' },
        { label: 'Riconsegnati', value: 'RETURNED' }
    ];
    protected viewMode: InventoryViewMode = 'TENANT';
    protected scope: InventoryAssignmentScope = 'POSSESSED';
    protected sortOptions: SelectItem[] = [];
    protected attention?: 'pending-decisions' | 'pending-returns' | 'expiring' | 'issues-unsafe' | 'issues-limiting';
    /** Aperto dalla riga delle cancellazioni della dashboard: il riquadro è evidenziato e riceve il focus, l'elenco non cambia. */
    protected erasureAttention = false;
    protected erasureRequestsLoaded = false;
    @ViewChild('erasurePanel') private erasurePanel?: ElementRef<HTMLElement>;
    protected readonly inventoryQrEnabled;
    protected readonly inventoryLoanSheetEnabled;
    protected readonly inventorySignatureEnabled;
    protected readonly assignmentStatusLabel = inventoryAssignmentStatusLabel;
    protected readonly decisionLabel = inventoryDecisionLabel;

    private readonly conditionLabels: Record<InventoryCondition, string> = {
        NEW: 'Nuovo',
        EXCELLENT: 'Eccellente',
        GOOD: 'Buono',
        FAIR: 'Discreto',
        TO_REPAIR: 'Da riparare',
        OUT_OF_SERVICE: 'Fuori servizio'
    };

    constructor(
        private readonly inventoryService: InventoryService,
        private readonly userInventoryService: UserInventoryService,
        private readonly keycloakService: KeycloakService,
        private readonly toastService: ToastService,
        private readonly confirmService: ConfirmService,
        private readonly listLayoutService: ListLayoutService,
        private readonly dialogService: DialogService,
        private readonly signatureService: SignatureService,
        tenantFeatureService: TenantFeatureService,
        private readonly route: ActivatedRoute,
        private readonly router: Router
    ) {
        super();
        this.inventoryQrEnabled = tenantFeatureService.inventoryQrEnabled;
        this.inventoryLoanSheetEnabled = tenantFeatureService.inventoryLoanSheetEnabled;
        this.inventorySignatureEnabled = tenantFeatureService.inventorySignatureEnabled;
        this.dataViewLazyLoadEvent = { first: 0, rows: 12, sortField: 'name', sortOrder: 1 };
    }

    protected get isAdmin(): boolean {
        return this.keycloakService.isTenantManager;
    }

    protected get personalView(): boolean {
        return this.viewMode === 'MINE';
    }

    protected get values(): Array<InventoryItem | InventoryAssignmentSummary> {
        return this.personalView ? this.assignments : this.items;
    }

    protected get emptyMessage(): string {
        if (this.searchTerm) return 'Prova a modificare o azzerare la ricerca.';
        if (!this.personalView) return 'Aggiungi il primo oggetto all’inventario.';
        return this.scope === 'POSSESSED' ? 'Non hai materiale attualmente in possesso.' : 'Non risultano consegne completamente riconsegnate.';
    }

    ngOnInit(): void {
        this.initializeListState('inventory');
        this.listLayoutService.observe('inventory', (value) => (this.layout = value));
        this.viewMode = this.isAdmin && this.route.snapshot.queryParamMap.get('view') !== 'mine' ? 'TENANT' : 'MINE';
        const attention = this.route.snapshot.queryParamMap.get('attention');
        if (attention && ['pending-decisions', 'pending-returns', 'expiring', 'issues-unsafe', 'issues-limiting'].includes(attention)) {
            this.attention = attention as typeof this.attention;
        }
        this.erasureAttention = this.isAdmin && this.viewMode === 'TENANT' && attention === 'erasure-requests';
        this.configureSortOptions();
        // Senza la funzionalità del tenant le API della firma rispondono 403: le prese visione si confermano senza codice.
        if (this.inventorySignatureEnabled())
            this.signatureService
                .getMethods()
                .pipe(first())
                .subscribe((methods) => (this.signatureEnabled = methods.enabled));
        if (this.isAdmin) this.loadErasureRequests();
        if (this.isAdmin && this.route.snapshot.queryParamMap.get('action') === 'new') {
            this.router.navigate([], {
                relativeTo: this.route,
                queryParams: { action: null },
                queryParamsHandling: 'merge',
                replaceUrl: true
            });
            this.addNew();
        }
    }

    protected onLayoutChange(value: ListLayout): void {
        this.layout = value;
        this.listLayoutService.set('inventory', value);
    }

    protected onViewChange(mode: InventoryViewMode): void {
        this.viewMode = mode;
        this.router.navigate([], {
            relativeTo: this.route,
            queryParams: { view: mode === 'MINE' ? 'mine' : null, attention: null },
            queryParamsHandling: 'merge',
            replaceUrl: true
        });
        this.searchTerm = '';
        this.attention = undefined;
        this.erasureAttention = false;
        this.selectedItems = [];
        this.selectedAssignments = [];
        this.totalRecords = 0;
        this.dataViewLazyLoadEvent = { ...this.dataViewLazyLoadEvent, first: 0 };
        this.configureSortOptions();
        this.loadElements(this.searchTerm);
    }

    protected onScopeChange(scope: InventoryAssignmentScope): void {
        this.scope = scope;
        this.selectedAssignments = [];
        this.dataViewLazyLoadEvent = { ...this.dataViewLazyLoadEvent, first: 0 };
        this.loadElements(this.searchTerm);
    }

    protected addNew(): void {
        if (!this.isAdmin || this.personalView) return;
        const dynamicDialogRef = this.dialogService.open(AddInventoryDialogComponent, {
            header: 'Aggiungi oggetto di inventario',
            closable: false,
            showHeader: false,
            draggable: true,
            resizable: true,
            modal: true,
            width: '40rem',
            breakpoints: { '767px': 'calc(100vw - 2rem)' }
        });

        dynamicDialogRef?.onClose.pipe(first()).subscribe((result?: InventoryItem) => {
            if (!result) return;
            this.inventoryService
                .createItem(result)
                .pipe(first())
                .subscribe(() => {
                    this.toastService.success('Oggetto aggiunto', 'Il bene è disponibile nell’inventario.');
                    this.loadElements(this.searchTerm);
                });
        });
    }

    protected get canSelect(): boolean {
        return this.isAdmin && !this.personalView;
    }

    protected isSelected(item: InventoryItem): boolean {
        return this.selectedItems.some((selected) => selected.id === item.id);
    }

    protected isAllSelected(items: InventoryItem[]): boolean {
        return items.length > 0 && items.every((item) => this.isSelected(item));
    }

    protected toggleSelection(item: InventoryItem): void {
        this.selectedItems = this.isSelected(item) ? this.selectedItems.filter((selected) => selected.id !== item.id) : [...this.selectedItems, item];
    }

    protected toggleSelectAll(items: InventoryItem[]): void {
        if (this.isAllSelected(items)) {
            this.selectedItems = this.selectedItems.filter((selected) => !items.some((item) => item.id === selected.id));
            return;
        }
        this.selectedItems = [...this.selectedItems, ...items.filter((item) => !this.isSelected(item))];
    }

    protected clearSelection(): void {
        this.selectedItems = [];
    }

    /** Consegne in possesso senza presa visione, accettabili insieme con un solo codice. */
    protected canSignDecision(assignment: InventoryAssignmentSummary): boolean {
        return this.personalView && this.signatureEnabled && this.scope === 'POSSESSED' && !assignment.decision;
    }

    protected get signableAssignments(): InventoryAssignmentSummary[] {
        return this.assignments.filter((assignment) => this.canSignDecision(assignment));
    }

    protected isAssignmentSelected(assignment: InventoryAssignmentSummary): boolean {
        return this.selectedAssignments.some((selected) => selected.id === assignment.id);
    }

    protected get allAssignmentsSelected(): boolean {
        const signable = this.signableAssignments;
        return signable.length > 0 && signable.every((assignment) => this.isAssignmentSelected(assignment));
    }

    protected toggleAssignment(assignment: InventoryAssignmentSummary): void {
        this.selectedAssignments = this.isAssignmentSelected(assignment) ? this.selectedAssignments.filter((selected) => selected.id !== assignment.id) : [...this.selectedAssignments, assignment];
    }

    protected toggleAllAssignments(): void {
        const signable = this.signableAssignments;
        if (this.allAssignmentsSelected) {
            this.selectedAssignments = this.selectedAssignments.filter((selected) => !signable.some((assignment) => assignment.id === selected.id));
            return;
        }
        this.selectedAssignments = [...this.selectedAssignments, ...signable.filter((assignment) => !this.isAssignmentSelected(assignment))];
    }

    protected clearAssignmentSelection(): void {
        this.selectedAssignments = [];
    }

    /** Accetta le consegne selezionate con un solo codice; il rifiuto resta nel dettaglio, con la motivazione. */
    protected signSelectedDecisions(): void {
        const selected = this.selectedAssignments;
        if (selected.length === 0 || selected.length > MAX_SIGNED_DECISIONS) return;
        const data: SignatureCodeDialogData = {
            heading: selected.length === 1 ? 'Firma la presa visione' : 'Firma le prese visione',
            subtitle: selected.length === 1 ? selected[0].inventoryNumber + ' – ' + selected[0].itemName : 'Accetti ' + selected.length + ' consegne con un solo codice',
            request: {
                purpose: 'ASSIGNMENT_DECISION',
                items: selected.map((assignment) => ({ assignmentId: assignment.id, revisionHash: assignment.revisionHash, decision: 'ACCEPTED' }))
            }
        };
        this.dialogService
            .open(SignatureCodeDialogComponent, {
                header: data.heading,
                showHeader: false,
                modal: true,
                width: '34rem',
                breakpoints: { '767px': 'calc(100vw - 1rem)' },
                data
            })
            ?.onClose.pipe(first())
            .subscribe((result?: SignatureCodeDialogResult) => {
                if (!result) return;
                if (result.confirmation) {
                    this.toastService.success(
                        selected.length === 1 ? 'Presa visione firmata' : 'Prese visione firmate',
                        selected.length === 1 ? 'La consegna è stata accettata con il codice.' : 'Le ' + selected.length + ' consegne sono state accettate con il codice.'
                    );
                }
                this.loadElements(this.searchTerm);
            });
    }

    protected generateLabels(): void {
        if (!this.selectedItems.length) return;
        this.dialogService
            .open(InventoryLabelDialogComponent, {
                header: 'Genera etichette',
                showHeader: false,
                modal: true,
                width: '40rem',
                breakpoints: { '767px': 'calc(100vw - 1rem)' },
                data: { items: this.selectedItems }
            })
            ?.onClose.pipe(first())
            .subscribe((request?: InventoryLabelRequest) => {
                if (!request) return;
                this.inventoryService
                    .generateLabels(request)
                    .pipe(first())
                    .subscribe((blob) => {
                        const url = URL.createObjectURL(blob);
                        const anchor = document.createElement('a');
                        anchor.href = url;
                        anchor.download = 'etichette-inventario.pdf';
                        anchor.click();
                        URL.revokeObjectURL(url);
                    });
            });
    }

    protected deleteSelectedItems(): void {
        const selected = this.selectedItems.filter((item) => !!item.id);
        if (!this.canSelect || selected.length === 0) return;
        this.confirmService.confirmDestructive({
            title: 'Elimina oggetti selezionati',
            consequence: `I ${selected.length} oggetti selezionati non saranno più visibili in inventario.`,
            actionLabel: 'Elimina definitivamente',
            accept: () =>
                forkJoin(selected.map((item) => this.inventoryService.deleteItem(item.id!)))
                    .pipe(first())
                    .subscribe(() => {
                        this.selectedItems = [];
                        this.toastService.success('Oggetti eliminati', `${selected.length} oggetti rimossi dall’inventario.`);
                        this.loadElements(this.searchTerm);
                    })
        });
    }

    protected deleteItem(item: InventoryItem): void {
        if (!item.id || !this.isAdmin || this.personalView) return;
        this.confirmService.confirmDestructive({
            title: 'Elimina oggetto',
            consequence: `“${item.name}” verrà rimosso dall’inventario.`,
            actionLabel: 'Elimina',
            accept: () =>
                this.inventoryService
                    .deleteItem(item.id!)
                    .pipe(first())
                    .subscribe(() => {
                        this.toastService.success('Oggetto eliminato', 'L’oggetto è stato rimosso dall’inventario.');
                        this.loadElements(this.searchTerm);
                    })
        });
    }

    protected completeErasure(request: InventoryErasureRequest): void {
        this.inventoryService
            .completeErasureRequest(request.id)
            .pipe(first())
            .subscribe(() => {
                this.toastService.success('Cancellazione completata', 'Lo storico inventario è stato pseudonimizzato.');
                this.loadErasureRequests();
            });
    }

    protected conditionLabel(condition: InventoryCondition): string {
        return this.conditionLabels[condition];
    }

    protected itemPhotoUrl(item: InventoryItem): string | undefined {
        const photo = item.photos?.find((value) => value.preview) ?? item.photos?.[0];
        return photo ? this.inventoryService.photoUrl(photo.id) : undefined;
    }

    protected assignmentPhotoUrl(assignment: InventoryAssignmentSummary): string | undefined {
        return assignment.photo ? this.userInventoryService.photoUrl(assignment.photo.id) : undefined;
    }

    private configureSortOptions(): void {
        if (this.personalView) {
            this.sortOptions = [
                { label: 'Consegna più recente', value: '!assignedAt' },
                { label: 'Consegna meno recente', value: 'assignedAt' },
                { label: 'Nome A-Z', value: 'item.name' },
                { label: 'Nome Z-A', value: '!item.name' },
                { label: 'Numero inventariale A-Z', value: 'item.inventoryNumber' }
            ];
            this.dataViewLazyLoadEvent = { ...this.dataViewLazyLoadEvent, sortField: 'assignedAt', sortOrder: -1 };
        } else {
            this.sortOptions = [
                { label: 'Nome A-Z', value: 'name' },
                { label: 'Nome Z-A', value: '!name' },
                { label: 'Numero inventariale A-Z', value: 'inventoryNumber' },
                { label: 'Numero inventariale Z-A', value: '!inventoryNumber' }
            ];
            this.dataViewLazyLoadEvent = { ...this.dataViewLazyLoadEvent, sortField: 'name', sortOrder: 1 };
        }
    }

    protected loadElements(search?: string): void {
        this.searchTerm = search ?? this.searchTerm;
        if (this.personalView) this.loadAssignments();
        else this.loadItems();
    }

    private loadItems(): void {
        this.selectedItems = [];
        const rows = this.dataViewLazyLoadEvent.rows || 10;
        const page = Math.floor((this.dataViewLazyLoadEvent.first || 0) / rows);
        const sortField = this.dataViewLazyLoadEvent.sortField || 'name';
        const sort = `${sortField},${(this.dataViewLazyLoadEvent.sortOrder || 1) > 0 ? 'asc' : 'desc'}`;
        this.loading = true;
        this.inventoryService
            .getItems(this.searchTerm, page, rows, sort, this.attention)
            .pipe(first())
            .subscribe({
                next: (result: Page<InventoryItem>) => {
                    this.items = result.content;
                    this.totalRecords = result.totalElements;
                    this.loading = false;
                },
                error: () => (this.loading = false)
            });
    }

    private loadAssignments(): void {
        this.selectedAssignments = [];
        const rows = this.dataViewLazyLoadEvent.rows || 10;
        const page = Math.floor((this.dataViewLazyLoadEvent.first || 0) / rows);
        const sortField = this.dataViewLazyLoadEvent.sortField || 'assignedAt';
        const sort = `${sortField},${(this.dataViewLazyLoadEvent.sortOrder || -1) > 0 ? 'asc' : 'desc'}`;
        this.loading = true;
        this.userInventoryService
            .getAssignments(this.searchTerm, this.scope, page, rows, sort, this.attention)
            .pipe(first())
            .subscribe({
                next: (result) => {
                    this.assignments = result.content;
                    this.totalRecords = result.totalElements;
                    this.loading = false;
                },
                error: () => (this.loading = false)
            });
    }

    private loadErasureRequests(): void {
        this.inventoryService
            .getErasureRequests()
            .pipe(first())
            .subscribe((values) => {
                this.erasureRequests = values;
                this.erasureRequestsLoaded = true;
                if (this.erasureAttention && values.length > 0) setTimeout(() => this.focusErasurePanel());
            });
    }

    private focusErasurePanel(): void {
        const panel = this.erasurePanel?.nativeElement;
        if (!panel) return;
        panel.scrollIntoView?.({ block: 'start' });
        panel.focus({ preventScroll: true });
    }
}
