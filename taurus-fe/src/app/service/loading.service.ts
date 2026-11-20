import { HttpContext, HttpContextToken } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { BehaviorSubject, Observable } from "rxjs";

/**
 * A request the page follows by itself, such as the upload of a PDF with its progress: the interceptor does not
 * cover the application with the loading indicator while it runs.
 */
export const WITHOUT_LOADING = new HttpContextToken<boolean>(() => false);

/** Declares a request that does not show the loading indicator. */
export const withoutLoading = (context: HttpContext = new HttpContext()): HttpContext => context.set(WITHOUT_LOADING, true);

@Injectable({
    providedIn: 'root'
})
export class LoadingService {
    private readonly _loading: BehaviorSubject<boolean> = new BehaviorSubject<boolean>(false);
    public get loading(): Observable<boolean> {
        return this._loading.asObservable();
    }
    public set loading(value: boolean) {
        this._loading.next(value);
    }
}