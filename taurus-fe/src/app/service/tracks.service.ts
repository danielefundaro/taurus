import { HttpClient, HttpContext, HttpEventType, HttpResponse } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { filter, map, Observable, tap } from 'rxjs';
import { RoleEnums } from '../constants';
import { ImageTransformRecipe, InstrumentSuggestionApplyRequest, InstrumentSuggestions, TrackPageAnalysis, TrackPageEditResult, TrackUploadJob, Tracks, TracksCriteria } from '../module';
import { CommonOpenSearchService } from './common-open-search.service';
import { KeycloakService } from './keycloak.service';
import { withoutLoading } from './loading.service';

@Injectable({
    providedIn: 'root'
})
export class TracksService extends CommonOpenSearchService<Tracks, TracksCriteria> {
    constructor(
        protected override readonly http: HttpClient,
        private readonly keycloakService: KeycloakService
    ) {
        super(http);
    }

    override resourceName(): string {
        if (this.keycloakService.currentUserRole === RoleEnums.USER_EXTERNAL) {
            return 'external/tracks';
        }
        if (this.keycloakService.currentUserRole === RoleEnums.USER) {
            return 'user/tracks';
        }
        return 'tracks';
    }

    public stream(id?: number): string {
        if (id) {
            return `${this.baseUrl}/${this.resourceName()}/${id}/stream`;
        }

        return `${this.baseUrl}/${this.resourceName()}/stream`;
    }

    /**
     * Sends a PDF without covering the application with the loading indicator: the caller shows the progress, as a
     * percentage of the bytes sent, and the job that the server returns follows the processing.
     */
    public uploadPdf(formData: FormData, id?: number, context?: HttpContext, progress?: (percent: number) => void): Observable<TrackUploadJob> {
        return this.http.post<TrackUploadJob>(this.stream(id), formData, { context: withoutLoading(context), reportProgress: true, observe: 'events' }).pipe(
            tap((event) => {
                if (event.type === HttpEventType.UploadProgress && event.total) progress?.(Math.round((100 * event.loaded) / event.total));
            }),
            filter((event): event is HttpResponse<TrackUploadJob> => event.type === HttpEventType.Response),
            map((response) => response.body as TrackUploadJob)
        );
    }

    public getUploadJobs(id: number): Observable<TrackUploadJob[]> {
        return this.http.get<TrackUploadJob[]>(`${this.baseUrl}/${this.resourceName()}/${id}/upload-jobs`);
    }

    public retryUploadJob(trackId: number, jobId: number): Observable<TrackUploadJob> {
        return this.http.post<TrackUploadJob>(`${this.baseUrl}/${this.resourceName()}/${trackId}/upload-jobs/${jobId}/retry`, {});
    }

    /** Archivia un caricamento non riuscito: esce dalla scheda del brano e dalla dashboard, il PDF caricato resta. */
    public dismissUploadJob(trackId: number, jobId: number): Observable<void> {
        return this.http.post<void>(`${this.baseUrl}/${this.resourceName()}/${trackId}/upload-jobs/${jobId}/dismiss`, {});
    }

    /** The open names of the instruments to add, grouped by name, with the parts that report them. */
    public getInstrumentSuggestions(trackId: number): Observable<InstrumentSuggestions> {
        return this.http.get<InstrumentSuggestions>(`${this.baseUrl}/tracks/${trackId}/instrument-suggestions`);
    }

    /** Applies the decisions in one transaction and returns the updated track. */
    public applyInstrumentSuggestions(trackId: number, request: InstrumentSuggestionApplyRequest, context?: HttpContext): Observable<Tracks> {
        return this.http.post<Tracks>(`${this.baseUrl}/tracks/${trackId}/instrument-suggestions/apply`, request, { context });
    }

    public analyzePage(trackId: number, scoreId: number, mediaId: number): Observable<TrackPageAnalysis> {
        return this.http.get<TrackPageAnalysis>(`${this.baseUrl}/tracks/${trackId}/scores/${scoreId}/media/${mediaId}/analysis`);
    }

    public editPage(trackId: number, scoreId: number, mediaId: number, recipe: ImageTransformRecipe, idempotencyKey: string): Observable<TrackPageEditResult> {
        return this.http.post<TrackPageEditResult>(`${this.baseUrl}/tracks/${trackId}/scores/${scoreId}/media/${mediaId}/edits`, recipe, {
            headers: { 'Idempotency-Key': idempotencyKey }
        });
    }
}
