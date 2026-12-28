import { signal } from '@angular/core';
import { DynamicDialogConfig, DynamicDialogRef } from 'primeng/dynamicdialog';
import { of } from 'rxjs';
import { CalendarEventDialogResult, CalendarEventSeriesPreview } from '../../module';
import { CalendarEventSeriesService, TenantFeatureService } from '../../service';
import { ConvocationReferenceService } from '../../components/convocation-editor/convocation-reference.service';
import { AddCalendarEventsDialogComponent } from './add-calendar-events-dialog.component';

describe('AddCalendarEventsDialogComponent', () => {
    function create(
        preview?: CalendarEventSeriesPreview,
        convocations = false
    ): {
        component: AddCalendarEventsDialogComponent;
        close: jasmine.Spy;
    } {
        const close = jasmine.createSpy('close');
        const seriesService = {
            preview: () => of(preview ?? ({ timeZone: 'Europe/Rome', occurrenceCount: 1, occurrences: [], lastOccurrence: new Date() } as CalendarEventSeriesPreview))
        } as unknown as CalendarEventSeriesService;
        const featureService = { financeEnabled: signal(true), eventConvocationsEnabled: signal(convocations) } as unknown as TenantFeatureService;
        const referenceService = { load: () => of({ instruments: [{ id: 3, name: 'Tromba' }], members: [] }) } as unknown as ConvocationReferenceService;
        const component = new AddCalendarEventsDialogComponent(
            { close } as unknown as DynamicDialogRef<AddCalendarEventsDialogComponent>,
            { data: { startDate: new Date(2026, 0, 31, 18, 0) } } as DynamicDialogConfig,
            seriesService,
            featureService,
            referenceService
        );
        component.ngOnInit();
        return { component, close };
    }

    it('says the rule in words, with the weekdays and the end chosen', () => {
        const { component } = create();
        component['recurring'] = true;
        component['frequency'] = 'WEEKLY';
        component['interval'] = 2;
        component['weekDays'] = ['MO', 'WE'];
        component['endType'] = 'COUNT';
        component['occurrenceCount'] = 8;

        expect(component['recurrenceSummary']).toBe('Ogni 2 settimane il Lun, Mer, alle 18:00, per 8 occorrenze.');
    });

    it('says a monthly rule with the day of the month and the end date', () => {
        const { component } = create();
        component['recurring'] = true;
        component['frequency'] = 'MONTHLY';
        component['interval'] = 1;
        component['endType'] = 'UNTIL';
        component['untilDate'] = new Date(2026, 11, 31);

        expect(component['recurrenceSummary']).toBe('Ogni mese il giorno 31, alle 18:00, fino al 31/12/2026.');
    });

    it('tells which months the rule skips and why', () => {
        const { component } = create({
            timeZone: 'Europe/Rome',
            occurrenceCount: 4,
            occurrences: [],
            lastOccurrence: new Date(),
            skippedMonths: ['2026-02', '2026-04']
        });
        component['recurring'] = true;
        component['frequency'] = 'MONTHLY';
        component['preview']();

        expect(component['skippedMonthsLabel']).toBe('2 mesi saltati perché il giorno 31 non esiste: febbraio 2026, aprile 2026.');
    });

    it('has no skipped months to report when the rule skips none', () => {
        const { component } = create();
        component['recurring'] = true;
        component['preview']();

        expect(component['skippedMonthsLabel']).toBe('');
    });

    it('sends the same idempotency key every time the series is submitted again', () => {
        const { component, close } = create();
        component['recurring'] = true;
        component['frequency'] = 'DAILY';
        component['event'].name = 'Prova';

        component['save']();
        component['save']();

        const [first, second] = close.calls.allArgs().map((args) => args[0] as CalendarEventDialogResult);
        expect(first.series?.idempotencyKey).toBeTruthy();
        expect(second.series?.idempotencyKey).toBe(first.series?.idempotencyKey);
    });

    it('creates the event with the criteria and the staffing chosen in the dialog', () => {
        const { component, close } = create(undefined, true);
        component['event'].name = 'Prova di sezione';
        expect(component['instruments'].map((instrument) => instrument.name)).toEqual(['Tromba']);

        component['convocation'] = { mode: 'SELECTED', instrumentIds: [], userIds: [], excludedUserIds: [] };
        component['save']();
        expect(close).withContext('a selective convocation without criteria').not.toHaveBeenCalled();

        component['convocation'] = { mode: 'SELECTED', instrumentIds: [3], userIds: [], excludedUserIds: [] };
        component['staffing'] = [{ instrumentId: 3, instrumentName: 'Tromba', requiredCount: 2 }];
        component['save']();

        const result = close.calls.mostRecent().args[0] as CalendarEventDialogResult;
        expect(result.event?.convocation).toEqual({ mode: 'SELECTED', rules: [{ type: 'INSTRUMENT', instrumentId: 3 }], staffing: [{ instrumentId: 3, requiredCount: 2 }] });
    });

    it('sends the convocation with the model of a new series', () => {
        const { component, close } = create(undefined, true);
        component['event'].name = 'Prova';
        component['recurring'] = true;
        component['convocation'] = { mode: 'SELECTED', instrumentIds: [3], userIds: [], excludedUserIds: [] };
        component['save']();

        expect((close.calls.mostRecent().args[0] as CalendarEventDialogResult).series?.template.convocation?.mode).toBe('SELECTED');
    });

    it('sends no convocation for an event of the whole association or without the feature', () => {
        const general = create(undefined, true);
        general.component['event'].name = 'Prova';
        general.component['save']();
        expect((general.close.calls.mostRecent().args[0] as CalendarEventDialogResult).event?.convocation).toBeUndefined();

        const disabled = create();
        disabled.component['event'].name = 'Prova';
        disabled.component['staffing'] = [{ instrumentId: 3, instrumentName: 'Tromba', requiredCount: 2 }];
        expect(disabled.component['instruments']).toEqual([]);
        disabled.component['save']();
        expect((disabled.close.calls.mostRecent().args[0] as CalendarEventDialogResult).event?.convocation).toBeUndefined();
    });
});
