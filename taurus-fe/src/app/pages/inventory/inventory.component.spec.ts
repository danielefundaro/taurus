import { ElementRef, signal } from '@angular/core';
import { fakeAsync, tick } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { DataViewLazyLoadEvent } from 'primeng/dataview';
import { DialogService } from 'primeng/dynamicdialog';
import { of } from 'rxjs';
import { InventoryAssignmentSummary, InventoryErasureRequest, InventoryItem, Page } from '../../module';
import { ConfirmService, InventoryService, KeycloakService, ListLayoutService, SignatureService, TenantFeatureService, ToastService, UserInventoryService } from '../../service';
import { InventoryComponent } from './inventory.component';

describe('InventoryComponent', () => {
    const request: InventoryErasureRequest = {
        id: 4,
        userIndex: 12,
        displayName: 'Mario Rossi',
        status: 'PENDING_INVENTORY_RESOLUTION',
        requestedAt: '2026-11-01T10:00:00+01:00'
    };

    function create(query: Record<string, string>, options: { manager?: boolean; requests?: InventoryErasureRequest[] } = {}) {
        const inventoryService = jasmine.createSpyObj<InventoryService>('InventoryService', ['getErasureRequests', 'getItems']);
        inventoryService.getErasureRequests.and.returnValue(of(options.requests ?? [request]));
        inventoryService.getItems.and.returnValue(of({ content: [item(1)], totalElements: 1 } as unknown as Page<InventoryItem>));
        const userInventoryService = jasmine.createSpyObj<UserInventoryService>('UserInventoryService', ['getAssignments']);
        userInventoryService.getAssignments.and.returnValue(of({ content: [assignment(5)], totalElements: 1 } as unknown as Page<InventoryAssignmentSummary>));
        const listLayoutService = jasmine.createSpyObj<ListLayoutService>('ListLayoutService', ['observe', 'set']);
        const router = jasmine.createSpyObj<Router>('Router', ['navigate']);
        router.navigate.and.resolveTo(true);
        const route = { snapshot: { queryParamMap: new Map(Object.entries(query)) } } as unknown as ActivatedRoute;
        const features = {
            inventoryQrEnabled: signal(false),
            inventoryLoanSheetEnabled: signal(false),
            inventorySignatureEnabled: signal(false)
        } as unknown as TenantFeatureService;

        const component = new InventoryComponent(
            inventoryService,
            userInventoryService,
            { isTenantManager: options.manager ?? true } as KeycloakService,
            {} as ToastService,
            {} as ConfirmService,
            listLayoutService,
            {} as DialogService,
            {} as SignatureService,
            features,
            route,
            router
        );
        const panel = document.createElement('section');
        panel.tabIndex = -1;
        spyOn(panel, 'focus');
        component['erasurePanel'] = new ElementRef(panel);
        return { component, inventoryService, userInventoryService, router, panel };
    }

    const item = (id: number): InventoryItem => ({ id, inventoryNumber: `INV-${id}`, name: `Oggetto ${id}`, totalQuantity: 1 }) as InventoryItem;
    const assignment = (id: number, decided = false): InventoryAssignmentSummary => ({ id, decision: decided ? { decision: 'ACCEPTED' } : undefined }) as unknown as InventoryAssignmentSummary;

    it('brings the pending erasures into focus when the dashboard row opens the page', fakeAsync(() => {
        const { component, panel } = create({ attention: 'erasure-requests' });

        component.ngOnInit();
        tick();

        expect(component['erasureAttention']).toBeTrue();
        expect(component['erasureRequestsLoaded']).toBeTrue();
        expect(panel.focus).toHaveBeenCalledOnceWith({ preventScroll: true });
        // The list keeps every assignment: the row highlights the box, it does not filter the inventory.
        expect(component['attention']).toBeUndefined();
    }));

    it('moves the focus nowhere when no erasure is waiting any more', fakeAsync(() => {
        const { component, panel } = create({ attention: 'erasure-requests' }, { requests: [] });

        component.ngOnInit();
        tick();

        expect(component['erasureAttention']).toBeTrue();
        expect(component['erasureRequestsLoaded']).toBeTrue();
        expect(panel.focus).not.toHaveBeenCalled();
    }));

    it('ignores the erasure attention in the personal view and for those who do not manage the tenant', fakeAsync(() => {
        const personal = create({ attention: 'erasure-requests', view: 'mine' });
        personal.component.ngOnInit();
        const member = create({ attention: 'erasure-requests' }, { manager: false });
        member.component.ngOnInit();
        tick();

        expect(personal.component['erasureAttention']).toBeFalse();
        expect(personal.panel.focus).not.toHaveBeenCalled();
        expect(member.component['erasureAttention']).toBeFalse();
        expect(member.inventoryService.getErasureRequests).not.toHaveBeenCalled();
    }));

    it('drops the highlight together with the other attention filters when the view changes', fakeAsync(() => {
        const { component, router } = create({ attention: 'erasure-requests' });
        component.ngOnInit();
        tick();
        spyOn(component as unknown as { loadElements: () => void }, 'loadElements');

        component['onViewChange']('MINE');

        expect(component['erasureAttention']).toBeFalse();
        expect(router.navigate).toHaveBeenCalledWith([], jasmine.objectContaining({ queryParams: { view: 'mine', attention: null } }));
    }));

    it('reads the items of the tenant with the page, the sort and the attention of the list', () => {
        const { component, inventoryService } = create({ attention: 'expiring' });
        component.ngOnInit();

        component['onLazyLoad']({ first: 24, rows: 12, sortField: 'inventoryNumber', sortOrder: -1 });
        component['onLazyLoad']({} as DataViewLazyLoadEvent);

        expect(inventoryService.getItems.calls.argsFor(0)).toEqual(['', 2, 12, 'inventoryNumber,desc', 'expiring']);
        expect(inventoryService.getItems.calls.argsFor(1)).toEqual(['', 0, 10, 'name,asc', 'expiring']);
        expect(component['values']).toEqual([item(1)]);
        expect(component['totalRecords']).toBe(1);
    });

    it('reads the own assignments of the chosen scope in the personal view', () => {
        const { component, inventoryService, userInventoryService } = create({ view: 'mine' }, { manager: false });
        component.ngOnInit();

        component['onLazyLoad']({} as DataViewLazyLoadEvent);
        component['onScopeChange']('RETURNED');

        expect(inventoryService.getItems).not.toHaveBeenCalled();
        expect(userInventoryService.getAssignments.calls.argsFor(0)).toEqual(['', 'POSSESSED', 0, 10, 'assignedAt,desc', undefined]);
        expect(userInventoryService.getAssignments.calls.mostRecent().args[1]).toBe('RETURNED');
        expect(component['values']).toEqual([assignment(5)]);
    });

    it('explains an empty list according to the search, the view and the scope', () => {
        const { component } = create({});
        component.ngOnInit();

        expect(component['emptyMessage']).toBe('Aggiungi il primo oggetto all’inventario.');
        component['searchTerm'] = 'leggio';
        expect(component['emptyMessage']).toBe('Prova a modificare o azzerare la ricerca.');
        component['searchTerm'] = '';
        component['viewMode'] = 'MINE';
        expect(component['emptyMessage']).toBe('Non hai materiale attualmente in possesso.');
        component['scope'] = 'RETURNED';
        expect(component['emptyMessage']).toBe('Non risultano consegne completamente riconsegnate.');
    });

    it('selects single items and the whole page, and clears the selection', () => {
        const { component } = create({});
        component.ngOnInit();
        const page = [item(1), item(2)];

        expect(component['canSelect']).toBeTrue();
        expect(component['isAllSelected']([])).toBeFalse();
        component['toggleSelection'](item(1));
        expect(component['isSelected'](item(1))).toBeTrue();
        component['toggleSelectAll'](page);
        expect(component['isAllSelected'](page)).toBeTrue();
        component['toggleSelectAll'](page);
        expect(component['selectedItems']).toEqual([]);
        component['toggleSelection'](item(2));
        component['toggleSelection'](item(2));
        expect(component['isSelected'](item(2))).toBeFalse();
        component['toggleSelection'](item(1));
        component['clearSelection']();
        expect(component['selectedItems']).toEqual([]);
    });

    it('selects for a signature only the own possessed assignments still without a decision', () => {
        const { component } = create({ view: 'mine' }, { manager: false });
        component.ngOnInit();
        component['signatureEnabled'] = true;
        component['assignments'] = [assignment(1), assignment(2, true), assignment(3)];

        expect(component['signableAssignments'].map((value) => value.id)).toEqual([1, 3]);
        expect(component['allAssignmentsSelected']).toBeFalse();
        component['toggleAssignment'](assignment(1));
        component['toggleAllAssignments']();
        expect(component['selectedAssignments'].map((value) => value.id)).toEqual([1, 3]);
        expect(component['allAssignmentsSelected']).toBeTrue();
        component['toggleAllAssignments']();
        expect(component['selectedAssignments']).toEqual([]);
        component['toggleAssignment'](assignment(3));
        component['toggleAssignment'](assignment(3));
        expect(component['isAssignmentSelected'](assignment(3))).toBeFalse();
        component['toggleAssignment'](assignment(1));
        component['clearAssignmentSelection']();
        expect(component['selectedAssignments']).toEqual([]);

        component['scope'] = 'RETURNED';
        expect(component['signableAssignments']).toEqual([]);
    });
});
