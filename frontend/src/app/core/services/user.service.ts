import { Injectable } from '@angular/core';
import { Observable, map } from 'rxjs';
import { Paged, PageResponse, PermissionDto, RoleDto, UserAssignment, UserDto } from '../models/models';
import { ApiBase } from './api.base';
import { params, toPaged } from './api.util';

export interface CreateUserRequest {
  username: string; email: string; fullName: string; phone: string | null; language: string; roles: string[]; password: string;
  /** Optional: defaults to the Main Branch. */
  branchId?: string;
}
export type UpdateUserRequest = Pick<CreateUserRequest, 'email' | 'fullName' | 'phone' | 'language'>;

@Injectable({ providedIn: 'root' })
export class UserService extends ApiBase {
  list(f: { q?: string; page?: number; size?: number }): Observable<Paged<UserDto>> {
    return this.http.get<PageResponse<UserDto>>(this.url('/users'), { params: params(f) }).pipe(map(toPaged));
  }
  me(): Observable<UserDto> { return this.http.get<UserDto>(this.url('/users/me')); }
  setMyLanguage(language: string): Observable<UserDto> { return this.http.patch<UserDto>(this.url('/users/me/language'), { language }); }
  create(r: CreateUserRequest): Observable<UserDto> { return this.http.post<UserDto>(this.url('/users'), r); }
  update(id: string, r: UpdateUserRequest): Observable<UserDto> { return this.http.put<UserDto>(this.url(`/users/${id}`), r); }
  setStatus(id: string, active: boolean): Observable<UserDto> { return this.http.patch<UserDto>(this.url(`/users/${id}/status`), { active }); }
  setRoles(id: string, roles: string[]): Observable<UserDto> { return this.http.put<UserDto>(this.url(`/users/${id}/roles`), { roles }); }
  transfer(id: string, branchId: string, reason: string | null): Observable<UserDto> {
    return this.http.put<UserDto>(this.url(`/users/${id}/branch`), { branchId, reason });
  }
  assignments(id: string): Observable<UserAssignment[]> { return this.http.get<UserAssignment[]>(this.url(`/users/${id}/assignments`)); }
  resetPassword(id: string, password: string): Observable<void> { return this.http.post<void>(this.url(`/users/${id}/reset-password`), { password }); }

  roles(): Observable<RoleDto[]> { return this.http.get<RoleDto[]>(this.url('/roles')); }
  permissions(): Observable<PermissionDto[]> { return this.http.get<PermissionDto[]>(this.url('/permissions')); }
  createRole(r: { name: string; description: string | null; permissions: string[] }): Observable<RoleDto> { return this.http.post<RoleDto>(this.url('/roles'), r); }
  updateRole(id: string, description: string | null): Observable<RoleDto> { return this.http.put<RoleDto>(this.url(`/roles/${id}`), { description }); }
  setRolePermissions(id: string, permissions: string[]): Observable<RoleDto> { return this.http.put<RoleDto>(this.url(`/roles/${id}/permissions`), { permissions }); }
  deleteRole(id: string): Observable<void> { return this.http.delete<void>(this.url(`/roles/${id}`)); }
}
