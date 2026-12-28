import { AttendanceIndicators, AttendanceOverview, AttendancePersonEvent, AttendancePersonStatistics, AttendanceRow } from '../../module';

// I dati di prova condivisi dagli spec delle statistiche: soltanto gli spec li importano.

/** Il testo come si legge: i frammenti di elementi diversi separati da uno spazio, che nel DOM non c'è. */
export function readable(element: Element): string {
    const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT);
    const parts: string[] = [];
    while (walker.nextNode()) parts.push(walker.currentNode.textContent!.replace(/\s+/g, ' ').trim());
    return parts.filter(Boolean).join(' ');
}

export function indicators(values: Partial<AttendanceIndicators> = {}): AttendanceIndicators {
    return {
        expected: 10,
        answers: 7,
        responseRate: 0.7,
        registeredEvents: 6,
        presences: 4,
        attendanceRate: 0.6667,
        fewEvents: false,
        available: 5,
        availableAbsent: 2,
        presentWithoutAvailability: 1,
        reliability: 0.6,
        unexpectedPresences: 0,
        ...values
    };
}

export const ANNA: AttendanceRow = { id: 1, label: 'Anna Rossi', eventType: null, indicators: indicators() };
/** Atteso a un evento senza registro: nessun tasso di presenza né affidabilità. */
export const BRUNO: AttendanceRow = {
    id: 2,
    label: 'Bruno Verdi',
    eventType: null,
    indicators: indicators({ expected: 1, answers: 0, responseRate: 0, registeredEvents: 0, presences: 0, attendanceRate: null, available: 0, availableAbsent: 0, presentWithoutAvailability: 0, reliability: null })
};

export function overview(values: Partial<AttendanceOverview> = {}): AttendanceOverview {
    return {
        from: '2027-01-01',
        to: '2027-12-31',
        groupBy: 'MEMBER',
        eventTypesAvailable: true,
        coverage: { events: 40, registered: 28, unregistered: 12 },
        totals: indicators({ expected: 11 }),
        rows: [ANNA, BRUNO],
        page: 0,
        size: 25,
        totalRows: 2,
        ...values
    };
}

export function personEvent(values: Partial<AttendancePersonEvent> = {}): AttendancePersonEvent {
    return { eventId: 42, name: 'Concerto di Natale', startDate: '2027-12-20T20:00:00Z', eventType: 'PERFORMANCE', expected: true, answer: 'AVAILABLE', registered: true, present: true, ...values };
}

export function person(values: Partial<AttendancePersonStatistics> = {}): AttendancePersonStatistics {
    return { from: '2027-01-01', to: '2027-12-31', userId: 1, name: 'Anna Rossi', eventTypesAvailable: true, indicators: indicators(), events: [personEvent()], ...values };
}
