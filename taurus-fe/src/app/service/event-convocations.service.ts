import { HttpClient, HttpContext } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { ConvocationPreview, ConvocationPreviewRequest, ConvocationRequest, EventConvocation, SeriesConvocation, SeriesConvocationRequest } from '../module';

/** Convocazioni e organico di eventi e serie, per i gestori dell'associazione. */
@Injectable({ providedIn: 'root' })
export class EventConvocationsService {
    private readonly eventsUrl = `${environment.baseUrl}/calendar-events`;
    private readonly seriesUrl = `${environment.baseUrl}/calendar-event-series`;

    constructor(private readonly http: HttpClient) {}

    get(eventId: number): Observable<EventConvocation> {
        return this.http.get<EventConvocation>(`${this.eventsUrl}/${eventId}/convocation`);
    }

    /** `version` è quella letta con la vista: una superata è respinta con 409. */
    replace(eventId: number, request: ConvocationRequest, context?: HttpContext): Observable<EventConvocation> {
        return this.http.put<EventConvocation>(`${this.eventsUrl}/${eventId}/convocation`, request, { context });
    }

    /** Riporta i convocati ai criteri salvati. */
    refresh(eventId: number): Observable<EventConvocation> {
        return this.http.post<EventConvocation>(`${this.eventsUrl}/${eventId}/convocation/refresh`, null);
    }

    invite(eventId: number, userId: number): Observable<EventConvocation> {
        return this.http.post<EventConvocation>(`${this.eventsUrl}/${eventId}/convocation/invitees`, { userId });
    }

    /** `null` restituisce la scelta dello strumento ai criteri. */
    changeInstrument(eventId: number, userId: number, instrumentId: number | null): Observable<EventConvocation> {
        return this.http.patch<EventConvocation>(`${this.eventsUrl}/${eventId}/convocation/invitees/${userId}`, { instrumentId });
    }

    preview(request: ConvocationPreviewRequest, context?: HttpContext): Observable<ConvocationPreview> {
        return this.http.post<ConvocationPreview>(`${this.eventsUrl}/convocation/preview`, request, { context });
    }

    getSeries(seriesId: number): Observable<SeriesConvocation> {
        return this.http.get<SeriesConvocation>(`${this.seriesUrl}/${seriesId}/convocation`);
    }

    replaceSeries(seriesId: number, request: SeriesConvocationRequest, context?: HttpContext): Observable<SeriesConvocation> {
        return this.http.put<SeriesConvocation>(`${this.seriesUrl}/${seriesId}/convocation`, request, { context });
    }
}
