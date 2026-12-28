import { Routes } from '@angular/router';
import { canActivateAuthRole } from '../../guard/auth-role.guard';
import { tenantFeatureGuard } from '../../guard/tenant-feature.guard';
import { canDeactivateUnsavedChanges } from '../../guard/unsaved-changes.guard';
import { RoleEnums } from '../../constants';
import { TenantFeature } from '../../module';
import { CalendarEventsComponent } from './calendar-events.component';
import { DetailComponent } from './detail/detail.component';
import { EventByUidComponent } from './uid/event-by-uid.component';

export default [
    {
        path: '',
        component: CalendarEventsComponent,
        canActivate: [canActivateAuthRole],
        data: { role: [RoleEnums.SUPER_ADMIN, RoleEnums.ADMIN, RoleEnums.BOARD, RoleEnums.ARCHIVIST, RoleEnums.USER, RoleEnums.USER_EXTERNAL] }
    },
    {
        // Before ':id': the feed links carry the calendar UID, which is not a numeric id.
        path: 'uid/:uid',
        component: EventByUidComponent,
        canActivate: [canActivateAuthRole],
        data: { role: [RoleEnums.SUPER_ADMIN, RoleEnums.ADMIN, RoleEnums.BOARD, RoleEnums.TREASURER, RoleEnums.ARCHIVIST, RoleEnums.USER, RoleEnums.USER_EXTERNAL] }
    },
    {
        // Before ':id' too. Loaded on its own: it is the only page that needs the charts.
        path: 'statistics',
        loadComponent: () => import('./statistics/attendance-statistics.component').then((module) => module.AttendanceStatisticsComponent),
        canActivate: [canActivateAuthRole, tenantFeatureGuard],
        data: { role: [RoleEnums.SUPER_ADMIN, RoleEnums.ADMIN, RoleEnums.BOARD], feature: TenantFeature.ATTENDANCE_STATISTICS }
    },
    {
        path: ':id',
        component: DetailComponent,
        canActivate: [canActivateAuthRole],
        canDeactivate: [canDeactivateUnsavedChanges],
        data: { role: [RoleEnums.SUPER_ADMIN, RoleEnums.ADMIN, RoleEnums.BOARD, RoleEnums.TREASURER, RoleEnums.ARCHIVIST, RoleEnums.USER, RoleEnums.USER_EXTERNAL] }
    }
] as Routes;
