import { CommonOpenSearchCriteria } from './common-open-search-criteria.module';
import { DateFilter, StateFilter, StringFilter } from './filter';

export class CalendarEventsCriteria extends CommonOpenSearchCriteria {
    startDate?: DateFilter;
    endDate?: DateFilter;
    location?: StringFilter;
    state?: StateFilter;
    /** I soli eventi per cui chi legge è atteso: convocato, o parte dell'associazione a cui l'evento si rivolge. */
    convokedOnly?: boolean;
}
