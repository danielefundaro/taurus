import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import {
    MembershipFeeCandidate,
    MembershipFeeLinkRequest,
    MembershipFeeMemberOption,
    MembershipFeePayment,
    MembershipFeePaymentRequest,
    MembershipFeePlan,
    MembershipFeePlanRequest,
    MembershipFeePosition,
    MembershipFeePositionFilters,
    MembershipFeePositionPage,
    MembershipFeePositionUpdate,
    OwnMembershipFee
} from '../module';

/** Gli endpoint delle quote associative: stati, totali e residui li calcola il backend. */
@Injectable({ providedIn: 'root' })
export class MembershipFeesService {
    private readonly baseUrl = `${environment.baseUrl}/finance/membership-fees`;

    constructor(private readonly http: HttpClient) {}

    getPlans(): Observable<MembershipFeePlan[]> {
        return this.http.get<MembershipFeePlan[]>(`${this.baseUrl}/plans`);
    }

    createPlan(request: MembershipFeePlanRequest, context?: HttpContext): Observable<MembershipFeePlan> {
        return this.http.post<MembershipFeePlan>(`${this.baseUrl}/plans`, request, { context });
    }

    updatePlan(id: number, request: MembershipFeePlanRequest, context?: HttpContext): Observable<MembershipFeePlan> {
        return this.http.put<MembershipFeePlan>(`${this.baseUrl}/plans/${id}`, request, { context });
    }

    deletePlan(id: number, context?: HttpContext): Observable<void> {
        return this.http.delete<void>(`${this.baseUrl}/plans/${id}`, { context });
    }

    generatePositions(planId: number, context?: HttpContext): Observable<{ created: number }> {
        return this.http.post<{ created: number }>(`${this.baseUrl}/plans/${planId}/positions/generate`, null, { context });
    }

    getPositions(planId: number, filters: MembershipFeePositionFilters = {}): Observable<MembershipFeePositionPage> {
        let params = new HttpParams();
        if (filters.status) params = params.set('status', filters.status);
        if (filters.overdue !== undefined && filters.overdue !== null) params = params.set('overdue', filters.overdue);
        if (filters.rateId) params = params.set('rateId', filters.rateId);
        if (filters.text?.trim()) params = params.set('text', filters.text.trim());
        params = params.set('page', filters.page ?? 0).set('size', filters.size ?? 50);
        return this.http.get<MembershipFeePositionPage>(`${this.baseUrl}/plans/${planId}/positions`, { params });
    }

    getAvailableMembers(planId: number): Observable<MembershipFeeMemberOption[]> {
        return this.http.get<MembershipFeeMemberOption[]>(`${this.baseUrl}/plans/${planId}/members`);
    }

    addPosition(planId: number, userId: number, rateId?: number | null, context?: HttpContext): Observable<MembershipFeePosition> {
        return this.http.post<MembershipFeePosition>(`${this.baseUrl}/plans/${planId}/positions`, { userId, rateId: rateId ?? null }, { context });
    }

    updatePosition(id: number, request: MembershipFeePositionUpdate, context?: HttpContext): Observable<MembershipFeePosition> {
        return this.http.patch<MembershipFeePosition>(`${this.baseUrl}/positions/${id}`, request, { context });
    }

    applyRate(planId: number, rateId: number, positionIds: number[], context?: HttpContext): Observable<{ updated: number }> {
        return this.http.post<{ updated: number }>(`${this.baseUrl}/plans/${planId}/positions/rate`, { rateId, positionIds }, { context });
    }

    deletePosition(id: number, context?: HttpContext): Observable<void> {
        return this.http.delete<void>(`${this.baseUrl}/positions/${id}`, { context });
    }

    registerPayment(request: MembershipFeePaymentRequest, context?: HttpContext): Observable<MembershipFeePayment> {
        return this.http.post<MembershipFeePayment>(`${this.baseUrl}/payments`, request, { context });
    }

    linkMovement(request: MembershipFeeLinkRequest, context?: HttpContext): Observable<MembershipFeePayment> {
        return this.http.post<MembershipFeePayment>(`${this.baseUrl}/payments/link`, request, { context });
    }

    /** I collegamenti del movimento: vuoto quando il movimento non paga quote. */
    getMovementPayment(movementId: number, context?: HttpContext): Observable<MembershipFeePayment[]> {
        return this.http.get<MembershipFeePayment[]>(`${this.baseUrl}/payments/movements/${movementId}`, { context });
    }

    unlinkMovement(movementId: number, context?: HttpContext): Observable<void> {
        return this.http.delete<void>(`${this.baseUrl}/payments/movements/${movementId}`, { context });
    }

    getCandidates(filters: { from?: string; to?: string; amount?: number | null; text?: string | null } = {}): Observable<MembershipFeeCandidate[]> {
        let params = new HttpParams();
        if (filters.from) params = params.set('from', filters.from);
        if (filters.to) params = params.set('to', filters.to);
        if (filters.amount !== undefined && filters.amount !== null) params = params.set('amount', filters.amount);
        if (filters.text?.trim()) params = params.set('text', filters.text.trim());
        return this.http.get<MembershipFeeCandidate[]>(`${this.baseUrl}/payments/candidates`, { params });
    }

    /** Senza posizioni scelte il promemoria va a tutte le posizioni da versare o parziali. */
    sendReminders(planId: number, positionIds: number[] = [], context?: HttpContext): Observable<{ sent: number }> {
        return this.http.post<{ sent: number }>(`${this.baseUrl}/plans/${planId}/reminders`, { positionIds }, { context });
    }

    exportPositions(planId: number, format: 'csv' | 'xlsx', context?: HttpContext): Observable<Blob> {
        return this.http.get(`${this.baseUrl}/plans/${planId}/report`, { params: new HttpParams().set('format', format), responseType: 'blob', context });
    }

    /** Le quote del socio autenticato, per il profilo. */
    getOwn(context?: HttpContext): Observable<OwnMembershipFee[]> {
        return this.http.get<OwnMembershipFee[]>(`${environment.baseUrl}/users/me/membership-fees`, { context });
    }
}
