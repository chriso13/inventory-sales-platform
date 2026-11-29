import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { TranslatePipe } from '../../core/pipes/translate.pipe';
import { NumberPipe } from '../../core/pipes/format.pipes';
import { Paged } from '../../core/models/models';

@Component({
  selector: 'app-pagination',
  imports: [TranslatePipe, NumberPipe],
  templateUrl: './pagination.html',
  styleUrl: './pagination.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Pagination {
  readonly data = input.required<Paged<unknown>>();
  readonly pageChange = output<number>();

  protected readonly from = computed(() => (this.data().total === 0 ? 0 : this.data().page * this.data().size + 1));
  protected readonly to = computed(() => Math.min(this.data().total, (this.data().page + 1) * this.data().size));
  protected readonly hasPrev = computed(() => this.data().page > 0);
  protected readonly hasNext = computed(() => this.data().page + 1 < this.data().pages);
}
