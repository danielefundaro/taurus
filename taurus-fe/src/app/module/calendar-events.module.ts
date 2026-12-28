import { StateEnums } from '../constants';
import { CommonFieldsOpenSearch } from './common-fields-open-search.module';
import { ConvocationMode, ConvocationRequest } from './event-convocation.module';
import { EventCost } from './event-cost.module';
import { EventPresentUser } from './event-present-user.module';
import { EventUserEntry } from './event-user-entry.module';

export class CalendarEvents extends CommonFieldsOpenSearch {
    startDate?: Date;
    endDate?: Date;
    location?: string;
    fee?: number;
    state?: StateEnums;
    costs?: EventCost[];
    availableUsers?: EventUserEntry[];
    unavailableUsers?: EventUserEntry[];
    presentUsers?: EventPresentUser[];
    reminderMinutes?: number;
    seriesId?: number;
    originalStartDate?: Date;
    seriesSequence?: number;
    seriesException?: boolean;
    /** Assente con le convocazioni disattivate: l'evento si rivolge a tutta l'associazione. */
    convocationMode?: ConvocationMode | null;
    /** Se il server aspetta una risposta da chi legge. */
    expectedToRespond?: boolean;
    /** Se chi legge è convocato; vuoto quando l'evento si rivolge a tutta l'associazione. */
    convoked?: boolean | null;
    convocationInstrumentId?: number | null;
    convocationInstrumentName?: string | null;
    /** Soltanto nella creazione: criteri e organico del nuovo evento o della nuova serie. */
    convocation?: ConvocationRequest;
}
