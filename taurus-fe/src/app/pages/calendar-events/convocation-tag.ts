import { CalendarEvents } from '../../module';

export interface ConvocationTag {
    label: string;
    severity: 'success' | 'secondary';
    icon: string;
}

/**
 * Come l'evento riguarda chi legge: «Convocato · Clarinetto» oppure «Non convocato». Nessuna etichetta quando l'evento
 * si rivolge a tutta l'associazione; «Non convocato» interessa solo chi partecipa agli eventi, non chi li gestisce.
 */
export function convocationTag(event: Pick<CalendarEvents, 'convoked' | 'convocationInstrumentName'>, participant: boolean): ConvocationTag | undefined {
    if (event.convoked === true) return { label: event.convocationInstrumentName ? `Convocato · ${event.convocationInstrumentName}` : 'Convocato', severity: 'success', icon: 'pi pi-megaphone' };
    if (event.convoked === false && participant) return { label: 'Non convocato', severity: 'secondary', icon: 'pi pi-minus-circle' };
    return undefined;
}
