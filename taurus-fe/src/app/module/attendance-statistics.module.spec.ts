import { attendanceCoverageText, attendanceRowLabel, formatRate } from './attendance-statistics.module';

describe('attendance statistics texts', () => {
    it('writes the rates as percentages and a dash for the ones without a denominator', () => {
        expect(formatRate(0.6667)).toBe('66,7%');
        expect(formatRate(0)).toBe('0%');
        expect(formatRate(1)).toBe('100%');
        expect(formatRate(null)).toBe('—');
    });

    it('names the rows in Italian, with a name for who plays no instrument', () => {
        const row = { id: null, label: null, eventType: null, indicators: {} as never };
        expect(attendanceRowLabel({ ...row, label: 'Tromba' })).toBe('Tromba');
        expect(attendanceRowLabel(row)).toBe('Senza strumento');
        expect((['PERFORMANCE', 'REHEARSAL', 'OTHER', 'UNSPECIFIED'] as const).map((eventType) => attendanceRowLabel({ ...row, eventType }))).toEqual(['Esibizione o concerto', 'Prova', 'Altro evento', 'Non indicato']);
    });

    it('tells how many events have no register', () => {
        const text = (events: number, unregistered: number) => attendanceCoverageText({ events, registered: events - unregistered, unregistered });
        expect(text(40, 12)).toBe('12 eventi su 40 non hanno presenze registrate: sono esclusi dai tassi di presenza.');
        expect(text(40, 1)).toBe('1 evento su 40 non ha presenze registrate: è escluso dai tassi di presenza.');
        expect(text(40, 0)).toBe('Tutti i 40 eventi conclusi hanno le presenze registrate.');
        expect(text(1, 0)).toBe('L’unico evento concluso ha le presenze registrate.');
        expect(text(0, 0)).toBe('Nessun evento concluso nel periodo.');
    });
});
