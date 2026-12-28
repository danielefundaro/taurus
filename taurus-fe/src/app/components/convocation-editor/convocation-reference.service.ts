import { Injectable } from '@angular/core';
import { first, forkJoin, map, Observable } from 'rxjs';
import { RoleEnums } from '../../constants';
import { EnsembleInstrument, UsersCriteria } from '../../module';
import { BooleanFilter } from '../../module/criteria/filter';
import { InstrumentsService, UsersService } from '../../service';
import { MemberOption, memberOptions } from './convocation-draft';

export interface ConvocationReference {
    /** Tutti gli strumenti, nell'ordine dell'organico di riferimento e con la famiglia. */
    instruments: EnsembleInstrument[];
    /** Chi partecipa agli eventi: chi gestisce soltanto l'associazione non si convoca. */
    members: MemberOption[];
}

/** Gli strumenti e le persone fra cui scegliere nei riquadri di convocazione e organico. */
@Injectable({ providedIn: 'root' })
export class ConvocationReferenceService {
    constructor(
        private readonly instrumentsService: InstrumentsService,
        private readonly usersService: UsersService
    ) {}

    load(): Observable<ConvocationReference> {
        const criteria = new UsersCriteria();
        criteria.page = 0;
        criteria.size = 1000;
        criteria.sort = ['lastName,asc'];
        criteria.active = new BooleanFilter({ equals: true });
        return forkJoin({ instruments: this.instrumentsService.ensembleReference().pipe(first()), users: this.usersService.getAll(criteria).pipe(first()) }).pipe(
            map(({ instruments, users }) => ({
                instruments,
                members: memberOptions((users.content ?? []).filter((user) => user.roles?.includes(RoleEnums.USER) || user.roles?.includes(RoleEnums.USER_EXTERNAL)))
            }))
        );
    }
}
