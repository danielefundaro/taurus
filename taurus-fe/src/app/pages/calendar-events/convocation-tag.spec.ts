import { convocationTag } from './convocation-tag';

describe('convocationTag', () => {
    it('says how the event concerns who takes part in it', () => {
        expect(convocationTag({ convoked: true, convocationInstrumentName: 'Clarinetto' }, true)?.label).toBe('Convocato · Clarinetto');
        expect(convocationTag({ convoked: true }, true)?.label).toBe('Convocato');
        expect(convocationTag({ convoked: false }, true)?.label).toBe('Non convocato');
    });

    it('says nothing for the events of the whole association, nor to who only manages them', () => {
        expect(convocationTag({}, true)).toBeUndefined();
        expect(convocationTag({ convoked: null }, true)).toBeUndefined();
        expect(convocationTag({ convoked: false }, false)).toBeUndefined();
        expect(convocationTag({ convoked: true, convocationInstrumentName: 'Oboe' }, false)?.label).toBe('Convocato · Oboe');
    });
});
