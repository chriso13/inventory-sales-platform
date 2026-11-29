import { Injectable, signal } from '@angular/core';

export interface Toast { id: number; kind: 'success' | 'error' | 'info'; text: string; }

@Injectable({ providedIn: 'root' })
export class ToastService {
  private next = 1;
  readonly toasts = signal<Toast[]>([]);

  success(text: string): void { this.push('success', text, 3500); }
  info(text: string): void { this.push('info', text, 4000); }
  error(text: string): void { this.push('error', text, 7000); }

  dismiss(id: number): void { this.toasts.update((l) => l.filter((t) => t.id !== id)); }

  private push(kind: Toast['kind'], text: string, ms: number): void {
    const id = this.next++;
    this.toasts.update((l) => [...l.slice(-3), { id, kind, text }]);
    setTimeout(() => this.dismiss(id), ms);
  }
}
