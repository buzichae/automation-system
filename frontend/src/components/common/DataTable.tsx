import type { ComponentProps, ReactNode } from 'react';
import { cn } from '@/lib/utils';

export type DataTableColumn<T> = {
  key: string;
  header: ReactNode;
  cell: (row: T) => ReactNode;
  /** 칸(th·td)에 더할 클래스: 너비·정렬 */
  className?: string;
  /** 본문 칸(td)에만 더할 클래스: 세로 위치를 시안과 맞출 때 */
  cellClassName?: string;
};

type DataTableProps<T> = Omit<ComponentProps<'table'>, 'children'> & {
  columns: DataTableColumn<T>[];
  rows: T[];
  getRowKey: (row: T) => string | number;
  /** 스크린 리더용 표 설명 */
  caption: string;
  /** 머리글 줄 배경을 바꿀 때 (시안마다 회색이 다르다) */
  headerClassName?: string;
  /** 줄마다 배경 등을 바꿀 때 (예: 오류 줄) */
  getRowClassName?: (row: T) => string | undefined;
};

/**
 * 시안의 표: 회색 머리글 줄 + 흰 본문 줄. 데이터는 props로만 받는다. 좁은 화면에서는 가로로 스크롤.
 * 스크롤 상자에 relative: 화면에서 숨긴 caption(sr-only, absolute)이 상자 밖 기준으로 잡혀 페이지 전체를 넓히지 않게 한다.
 * 시안은 64px 줄에서 글자를 위 16px(버튼은 12px)에 두어 가운데보다 2px 위에 있다 → 칸 아래 여백 4px(pb-1)로 맞춘다.
 */
export function DataTable<T>({ columns, rows, getRowKey, caption, headerClassName, getRowClassName, className, ...props }: DataTableProps<T>) {
  return (
    <div className="relative w-full overflow-x-auto rounded-t-lg shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)]">
      <table className={cn('w-full min-w-[960px] border-collapse text-left', className)} {...props}>
        <caption className="sr-only">{caption}</caption>
        <thead>
          <tr className={cn('h-16 bg-gray-200 dark:bg-greyscale-600', headerClassName)}>
            {columns.map((c) => (
              <th key={c.key} scope="col" className={cn('px-4 pb-1 text-lg font-semibold leading-7 text-zinc-600 dark:text-greyscale-50', c.className)}>
                {c.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={getRowKey(row)} className={cn('h-16 bg-white dark:bg-greyscale-800 dark:border-b dark:border-greyscale-700 dark:last:border-b-0', getRowClassName?.(row))}>
              {columns.map((c) => (
                <td key={c.key} className={cn('px-4 pb-1 text-lg leading-7', c.className, c.cellClassName)}>
                  {c.cell(row)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
