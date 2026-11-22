import { HttpEventType, provideHttpClient, withXhr } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../environments/environment';
import { RoleEnums } from '../constants';
import { ImageTransformRecipe } from '../module';
import { KeycloakService } from './keycloak.service';
import { WITHOUT_LOADING } from './loading.service';
import { TracksService } from './tracks.service';

describe('TracksService image editing', () => {
    let service: TracksService;
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(withXhr()), provideHttpClientTesting(), { provide: KeycloakService, useValue: { currentUserRole: RoleEnums.ARCHIVIST } }]
        });
        service = TestBed.inject(TracksService);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    it('sends a PDF without the loading indicator and reports the bytes sent', () => {
        const progress: number[] = [];
        let job: unknown;
        service.uploadPdf(new FormData(), 4, undefined, (percent) => progress.push(percent)).subscribe((value) => (job = value));

        const request = http.expectOne(`${environment.baseUrl}/tracks/4/stream`);
        expect(request.request.context.get(WITHOUT_LOADING)).toBeTrue();
        expect(request.request.reportProgress).toBeTrue();
        request.event({ type: HttpEventType.UploadProgress, loaded: 25, total: 100 });
        request.event({ type: HttpEventType.UploadProgress, loaded: 100, total: 100 });
        request.flush({ id: 9, trackId: 4, status: 'TO_PROCESS' });

        expect(progress).toEqual([25, 100]);
        expect(job).toEqual({ id: 9, trackId: 4, status: 'TO_PROCESS' });
    });

    it('uses the contextual track page endpoint for analysis', () => {
        service.analyzePage(1, 2, 3).subscribe();

        const request = http.expectOne(`${environment.baseUrl}/tracks/1/scores/2/media/3/analysis`);
        expect(request.request.method).toBe('GET');
        request.flush({});
    });

    it('sends the recipe and idempotency key when saving', () => {
        const recipe: ImageTransformRecipe = {
            expectedTrackVersion: 4,
            recipeVersion: 1,
            rotationQuarterTurns: 1,
            deskewDegrees: 0,
            crops: [],
            grayscale: false,
            brightness: 0,
            contrast: 0,
            autoContrast: false,
            threshold: null
        };

        service.editPage(1, 2, 3, recipe, 'request-id').subscribe();

        const request = http.expectOne(`${environment.baseUrl}/tracks/1/scores/2/media/3/edits`);
        expect(request.request.method).toBe('POST');
        expect(request.request.headers.get('Idempotency-Key')).toBe('request-id');
        expect(request.request.body).toEqual(recipe);
        request.flush({});
    });

    it('archives a failed upload of the track with an empty command', () => {
        let done = false;
        service.dismissUploadJob(4, 9).subscribe(() => (done = true));

        const request = http.expectOne(`${environment.baseUrl}/tracks/4/upload-jobs/9/dismiss`);
        expect(request.request.method).toBe('POST');
        expect(request.request.body).toEqual({});
        request.flush(null, { status: 204, statusText: 'No Content' });

        expect(done).toBeTrue();
    });
});
