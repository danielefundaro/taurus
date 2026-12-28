import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { AttendanceFilters, AttendanceGroup, AttendanceOverview, AttendancePeriod, AttendancePersonStatistics, AttendanceQuery, AttendanceUncoveredEvent } from '../module';

/** Gli endpoint delle statistiche delle presenze: quelle di tutti ai gestori, le proprie a ciascuno. */
@Injectable({ providedIn: 'root' })
export class AttendanceStatisticsService {
    private readonly baseUrl = `${environment.baseUrl}/calendar-statistics/attendance`;

    constructor(private readonly http: HttpClient) {}

    getOverview(filters: AttendanceFilters, groupBy: AttendanceGroup, query: AttendanceQuery, context?: HttpContext): Observable<AttendanceOverview> {
        const params = this.params(filters).set('groupBy', groupBy).set('page', query.page).set('size', query.size).set('sort', query.sort);
        return this.http.get<AttendanceOverview>(this.baseUrl, { params, context });
    }

    /** Il dettaglio per evento di un socio: segue il periodo e il tipo di evento, non il filtro per strumento. */
    getMember(userId: number, filters: AttendanceFilters, context?: HttpContext): Observable<AttendancePersonStatistics> {
        return this.http.get<AttendancePersonStatistics>(`${this.baseUrl}/members/${userId}`, { params: this.params({ ...filters, instrumentId: null }), context });
    }

    getUncoveredEvents(filters: AttendanceFilters, context?: HttpContext): Observable<AttendanceUncoveredEvent[]> {
        return this.http.get<AttendanceUncoveredEvent[]>(`${this.baseUrl}/uncovered-events`, { params: this.params({ ...filters, instrumentId: null }), context });
    }

    export(filters: AttendanceFilters, groupBy: AttendanceGroup, sort: string, format: 'csv' | 'xlsx', context?: HttpContext): Observable<Blob> {
        const params = this.params(filters).set('groupBy', groupBy).set('sort', sort).set('format', format);
        return this.http.get(`${this.baseUrl}/report`, { params, responseType: 'blob', context });
    }

    /** Le statistiche dell'utente autenticato, per il profilo. */
    getOwn(period: AttendancePeriod, context?: HttpContext): Observable<AttendancePersonStatistics> {
        return this.http.get<AttendancePersonStatistics>(`${environment.baseUrl}/users/me/attendance-statistics`, { params: this.params(period), context });
    }

    private params(filters: AttendanceFilters): HttpParams {
        let params = new HttpParams().set('from', filters.from).set('to', filters.to);
        if (filters.instrumentId) params = params.set('instrumentId', filters.instrumentId);
        if (filters.eventType) params = params.set('eventType', filters.eventType);
        return params;
    }
}
