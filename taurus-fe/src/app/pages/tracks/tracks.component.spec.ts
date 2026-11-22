import { ActivatedRoute, Router } from '@angular/router';
import { DialogService } from 'primeng/dynamicdialog';
import { of } from 'rxjs';
import { Page, Tracks, TracksCriteria } from '../../module';
import { ConfirmService, ListLayoutService, OperationalDashboardService, PrinterService, ToastService, TracksService } from '../../service';
import { TracksComponent } from './tracks.component';

describe('TracksComponent', () => {
    const track = (id: number): Tracks => ({ id, name: `Brano ${id}` }) as Tracks;
    const page = (ids: number[]): Page<Tracks> => ({ content: ids.map(track), totalElements: ids.length }) as unknown as Page<Tracks>;

    function create(query: Record<string, string>, attentionIds: number[] = [7, 3, 5]) {
        const tracksService = jasmine.createSpyObj<TracksService>('TracksService', ['getAll']);
        // The server returns the tracks in its own order: the page puts them back in the order of the row.
        tracksService.getAll.and.callFake((criteria?: TracksCriteria) => of(page([...(criteria?.id?.in ?? [1, 2])].sort((a, b) => a - b))));
        const dashboardService = jasmine.createSpyObj<OperationalDashboardService>('OperationalDashboardService', ['getAttentionTracks']);
        dashboardService.getAttentionTracks.and.returnValue(of(attentionIds));
        const listLayoutService = jasmine.createSpyObj<ListLayoutService>('ListLayoutService', ['observe', 'set']);
        const router = jasmine.createSpyObj<Router>('Router', ['navigate']);
        router.navigate.and.resolveTo(true);
        const route = { snapshot: { queryParamMap: new Map(Object.entries(query)) } } as unknown as ActivatedRoute;

        const component = new TracksComponent(tracksService, {} as PrinterService, {} as ToastService, {} as DialogService, {} as ConfirmService, listLayoutService, router, route, dashboardService);
        component.ngOnInit();
        return { component, tracksService, dashboardService, router };
    }

    const shown = (component: TracksComponent): number[] => component['tracks'].map((value) => value.id!);

    it('lists only the tracks of the failed uploads, from the most recent failure', () => {
        const { component, tracksService, dashboardService } = create({ attention: 'upload-failed' });

        component['onLazyLoad']({ first: 0, rows: 12, sortField: 'name', sortOrder: 1 });

        expect(dashboardService.getAttentionTracks).toHaveBeenCalledOnceWith('upload-failed');
        const criteria = tracksService.getAll.calls.mostRecent().args[0]!;
        expect(criteria.id?.in).toEqual([7, 3, 5]);
        expect(criteria.size).toBe(3);
        expect(shown(component)).toEqual([7, 3, 5]);
        expect(component['totalRecords']).toBe(3);
        expect(component['loading']).toBeFalse();
    });

    it('pages the tracks of the row here and reads the row only once', () => {
        const ids = Array.from({ length: 14 }, (_, index) => 100 - index);
        const { component, dashboardService } = create({ attention: 'upload-failed' }, ids);

        component['onLazyLoad']({ first: 0, rows: 12, sortField: 'name', sortOrder: 1 });
        component['onLazyLoad']({ first: 12, rows: 12, sortField: 'name', sortOrder: 1 });

        expect(dashboardService.getAttentionTracks).toHaveBeenCalledTimes(1);
        expect(shown(component)).toEqual([88, 87]);
        expect(component['totalRecords']).toBe(14);
    });

    it('asks nothing of the tracks when the row counts none of them any more', () => {
        const { component, tracksService } = create({ attention: 'upload-failed' }, []);

        component['onLazyLoad']({ first: 0, rows: 12, sortField: 'name', sortOrder: 1 });

        expect(tracksService.getAll).not.toHaveBeenCalled();
        expect(shown(component)).toEqual([]);
        expect(component['totalRecords']).toBe(0);
        expect(component['loading']).toBeFalse();
    });

    it('goes back to the whole list, with the same search, when the filter is cleared', () => {
        const { component, tracksService, router } = create({ attention: 'upload-failed' });
        component['onLazyLoad']({ first: 0, rows: 12, sortField: 'name', sortOrder: 1 });
        component['searchTerm'] = 'marcia';

        component['clearAttention']();

        expect(component['attention']).toBeUndefined();
        expect(router.navigate).toHaveBeenCalledOnceWith([], jasmine.objectContaining({ queryParams: { attention: null }, replaceUrl: true }));
        const criteria = tracksService.getAll.calls.mostRecent().args[0]!;
        expect(criteria.id).toBeUndefined();
        expect(criteria.name?.contains).toBe('marcia');
    });

    it('shows at most three types of a track and counts the others', () => {
        const { component } = create({});

        expect(component['visibleTypes']({ id: 1, type: ['Marcia', 'Inno', 'Valzer', 'Polka'] } as Tracks)).toEqual(['Marcia', 'Inno', 'Valzer']);
        expect(component['hiddenTypes']({ id: 1, type: ['Marcia', 'Inno', 'Valzer', 'Polka'] } as Tracks)).toBe(1);
        expect(component['visibleTypes']({ id: 2 } as Tracks)).toEqual([]);
        expect(component['hiddenTypes']({ id: 2 } as Tracks)).toBe(0);
    });

    it('reads the whole list with the page, the sort and the search of the user', () => {
        const { component, tracksService } = create({});
        component['searchTerm'] = 'inno';

        component['onLazyLoad']({ first: 24, rows: 12, sortField: 'name', sortOrder: -1 });

        const criteria = tracksService.getAll.calls.mostRecent().args[0]!;
        expect(criteria.page).toBe(2);
        expect(criteria.size).toBe(12);
        expect(criteria.sort).toEqual(['name,desc']);
        expect(criteria.name?.contains).toBe('inno');
        expect(component['totalRecords']).toBe(2);
        component['searchTerm'] = '';
        component['onLazyLoad']({ first: 0, rows: 12, sortField: 'name', sortOrder: 1 });
    });

    it('ignores an attention it does not know', () => {
        const { component, tracksService, dashboardService } = create({ attention: 'something-else' });

        component['onLazyLoad']({ first: 0, rows: 12, sortField: 'name', sortOrder: 1 });

        expect(dashboardService.getAttentionTracks).not.toHaveBeenCalled();
        expect(tracksService.getAll.calls.mostRecent().args[0]!.id).toBeUndefined();
    });
});
