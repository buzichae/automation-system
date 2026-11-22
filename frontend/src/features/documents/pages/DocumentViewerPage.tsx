import { ChevronLeft, ChevronRight, X } from 'lucide-react';
import { generatePath, Link, useParams } from 'react-router';
import { paths } from '@/app/paths';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { nlpErrorText } from '@/lib/api/errors';
import { cn } from '@/lib/utils';
import { useBusinessStore } from '@/stores/business';
import { documentFileUrl } from '../api';
import { useDocuments } from '../hooks';
import { businessLabel } from '../labels';

const iconLink = 'flex items-center justify-center rounded-sm text-zinc-600 dark:text-greyscale-300 focus-visible:outline-2 focus-visible:outline-orange-600';

/**
 * 문서 보기 (시안 기준). 문서 한 건을 주는 API가 없어 목록에서 같은 id를 찾아 제목·사업을 보이고,
 * PDF는 브라우저 내장 뷰어(iframe)로 연다. 좌우 화살표는 목록 순서의 이전·다음 문서로 간다.
 */
export function DocumentViewerPage() {
  const { id } = useParams();
  const business = useBusinessStore((s) => s.business);
  const documents = useDocuments(business ?? '');

  const list = documents.data?.documents ?? [];
  const index = list.findIndex((d) => d.id === id);
  const doc = index >= 0 ? list[index] : undefined;
  const prev = index > 0 ? list[index - 1] : undefined;
  const next = index >= 0 && index < list.length - 1 ? list[index + 1] : undefined;

  return (
    <div className="relative flex flex-col">
      <Link to={paths.docs} aria-label="문서 목록으로" className={cn(iconLink, 'absolute right-0 top-0 size-8 lg:-right-[42px] lg:-top-[33px]')}>
        <X aria-hidden="true" className="size-5" />
      </Link>

      {business === null ? (
        <EmptyState title="위에서 사업을 고르면 문서를 볼 수 있어요." />
      ) : documents.isPending ? (
        <LoadingState label="문서를 불러오는 중" rows={3} />
      ) : documents.isError ? (
        <ErrorState title="문서를 불러오지 못했어요." description={nlpErrorText(documents.error)} onRetry={() => void documents.refetch()} />
      ) : !doc ? (
        <EmptyState
          title="문서를 찾을 수 없어요."
          description="지금 고른 사업에서 볼 수 없는 문서일 수 있어요."
          action={
            <Link to={paths.docs} className="text-base font-medium text-orange-600 underline underline-offset-2">
              문서 목록으로
            </Link>
          }
        />
      ) : (
        <>
          <h1 className="pr-10 text-2xl font-semibold leading-10 text-black dark:text-greyscale-50">{doc.title}</h1>
          {/* 시안: 정보 줄은 제목 아래로 2px 겹친다(위에서 86px) */}
          <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-greyscale-300">{businessLabel(doc.business)}</p>

          <div className="mt-[41px] flex h-[70vh] flex-col rounded-2xl bg-slate-50 dark:bg-greyscale-800 p-4 shadow-[0px_0px_4px_0px_rgba(0,0,0,0.25)] lg:h-[1090px] lg:p-8">
            <iframe
              title={doc.title}
              src={documentFileUrl(doc.id, business)}
              className="w-full flex-1 rounded-2xl bg-gray-200 dark:bg-greyscale-700"
            />
          </div>

          {prev && (
            <Link
              to={generatePath(paths.docDetail, { id: prev.id })}
              aria-label={`이전 문서: ${prev.title}`}
              className={cn(iconLink, 'absolute left-0 top-[381px] hidden h-10 w-6 lg:flex lg:-left-[43px]')}
            >
              <ChevronLeft aria-hidden="true" className="h-10 w-6" />
            </Link>
          )}
          {next && (
            <Link
              to={generatePath(paths.docDetail, { id: next.id })}
              aria-label={`다음 문서: ${next.title}`}
              className={cn(iconLink, 'absolute right-0 top-[381px] hidden h-10 w-6 lg:flex lg:-right-[43px]')}
            >
              <ChevronRight aria-hidden="true" className="h-10 w-6" />
            </Link>
          )}
        </>
      )}
    </div>
  );
}
