import { Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { Notices, NoticesCriteria } from '../module';
import { withSilentErrors } from './api-error-context';
import { CommonService } from './common.service';

@Injectable({
    providedIn: 'root'
})
export class NoticesService extends CommonService<Notices, NoticesCriteria> {
    override resourceName(): string {
        return 'notices';
    }

    public countUnread(): Observable<number> {
        // The badge is refreshed in the background and keeps its last value: a failure needs no toast.
        return this.http.get<number>(`${this.baseUrl}/${this.resourceName()}/unread/count`, { context: withSilentErrors() });
    }

    public markAllAsRead(): Observable<Notices> {
        return this.http.patch<Notices>(`${this.baseUrl}/${this.resourceName()}/read-all`, {});
    }

    public markAsRead(id: number): Observable<Notices> {
        return this.http.patch<Notices>(`${this.baseUrl}/${this.resourceName()}/${id}/read`, {});
    }

    public deleteAll(): Observable<void> {
        return this.http.delete<void>(`${this.baseUrl}/${this.resourceName()}/delete-all`, {});
    }

    public snooze(id: number, until: Date): Observable<Notices> {
        return this.http.patch<Notices>(`${this.baseUrl}/${this.resourceName()}/${id}/snooze`, { until: until.toISOString() });
    }

    public unsnooze(id: number): Observable<Notices> {
        return this.http.patch<Notices>(`${this.baseUrl}/${this.resourceName()}/${id}/unsnooze`, {});
    }
}
