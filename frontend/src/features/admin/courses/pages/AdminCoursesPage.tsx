import { useState } from 'react';
import { Link } from 'react-router';
import { paths } from '@/app/paths';
import { DataTable, type DataTableColumn } from '@/components/common/DataTable';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { LoadingState } from '@/components/common/LoadingState';
import { ApiError } from '@/lib/api/errors';
import { useUrlParam } from '@/lib/url-state';
import { cn } from '@/lib/utils';
import { useBusinessStore } from '@/stores/business';
import type { Course, CourseStatus, LengthType } from '@/types/api';
import { CourseFormPanel, type CourseFormMode } from '../components/CourseFormPanel';
import { DeleteCourseDialog } from '../components/DeleteCourseDialog';
import { useAdminCourses, useDeleteCourse, useRestoreCourse } from '../hooks';

/** 한 번에 받는 과정 수(서버 상한). 시안에 페이지 이동이 없다 */
const PAGE_SIZE = 100;

const LENGTH_LABEL: Record<LengthType, string> = { LONG: '장기', SHORT: '단기' };
const STATUS_LABEL: Record<CourseStatus, string> = { UPCOMING: '예정', ONGOING: '진행', ENDED: '종료' };

const cellText = 'font-medium text-neutral-700 dark:text-greyscale-300';
const button = 'rounded-lg px-3 py-1 text-lg font-bold leading-7 whitespace-nowrap cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-orange-600';
const darkButton = `${button} bg-zinc-600 text-white`;
const outlineButton = `${button} h-9 bg-zinc-100 dark:bg-greyscale-800 text-zinc-900 dark:text-greyscale-50 outline outline-1 -outline-offset-1 outline-neutral-400`;

/**
 * 과정 · 담당 배정 (관리자, 시안 기준). 진행 중/보관됨은 주소 쿼리 `?tab=archived`.
 * 과정 등록·일정 변경·담당자 변경은 오른쪽 패널(`CourseFormPanel`)에서 한다.
 */
export function AdminCoursesPage() {
  const selectedBusiness = useBusinessStore((s) => s.business);
  const business = selectedBusiness ?? undefined;
  const [tabParam, setTabParam] = useUrlParam('tab');
  const archived = tabParam === 'archived';
  const courses = useAdminCourses({ business, archived, size: PAGE_SIZE });
  const remove = useDeleteCourse();
  const restore = useRestoreCourse();
  const [deleting, setDeleting] = useState<Course | null>(null);
  const [form, setForm] = useState<{ mode: CourseFormMode; course: Course | null } | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  function handleDelete() {
    if (!deleting) return;
    const key = deleting.externalKey;
    remove.mutate(deleting.id, {
      onSuccess: (res) => {
        setDeleting(null);
        setNotice(res.result === 'ARCHIVED' ? `${key} 과정을 보관했어요. 「보관됨」에서 복원할 수 있어요.` : `${key} 과정을 삭제했어요.`);
      },
    });
  }

  const columns: DataTableColumn<Course>[] = [
    { key: 'key', header: '외부 키', className: 'w-[12.2%] pl-[43px]', cell: (c) => <span className="font-bold text-zinc-900 dark:text-greyscale-50">{c.externalKey}</span> },
    { key: 'name', header: '과정명', className: 'w-[14.9%] pl-0', cell: (c) => <span className="font-bold text-zinc-900 dark:text-greyscale-50">{c.name}</span> },
    { key: 'period', header: '기간', className: 'w-[20.9%] pl-0', cell: (c) => <span className={cellText}>{c.startDate} ~ {c.endDate}</span> },
    { key: 'length', header: '길이', className: 'w-[8.7%] pl-0', cell: (c) => <span className={cellText}>{LENGTH_LABEL[c.lengthType]}</span> },
    { key: 'org', header: '조직 단위', className: 'w-[11.8%] pl-0', cell: (c) => <span className={cellText}>{c.orgUnit}</span> },
    { key: 'status', header: '상태', className: 'w-[10.4%] pl-0', cell: (c) => <span className={cellText}>{STATUS_LABEL[c.status]}</span> },
    {
      key: 'actions',
      header: <span className="sr-only">처리</span>,
      className: 'pl-0',
      cell: (c) =>
        archived ? (
          <button type="button" disabled={restore.isPending} onClick={() => restore.mutate(c.id, { onSuccess: () => setNotice(`${c.externalKey} 과정을 복원했어요.`) })} className={darkButton}>
            복원
          </button>
        ) : (
          // 시안: 줄 안 버튼은 위에서 13px
          <div className="relative top-px flex items-center gap-2">
            <button type="button" onClick={() => setForm({ mode: 'schedule', course: c })} className={darkButton}>
              일정 변경
            </button>
            <button type="button" onClick={() => setForm({ mode: 'assign', course: c })} className={outlineButton}>
              담당자
            </button>
            <button type="button" onClick={() => setDeleting(c)} className={`${button} bg-red-400 text-white`}>
              삭제
            </button>
          </div>
        ),
    },
  ];

  const actionError = remove.error ?? restore.error;

  return (
    <div className="flex flex-col">
      <h1 className="text-2xl font-semibold leading-10 text-black dark:text-greyscale-50">과정</h1>
      {/* 시안: 설명 줄은 위에서 86px (제목과 2px 겹침) */}
      <p className="-mt-0.5 text-xs font-medium leading-4 text-neutral-700 dark:text-greyscale-300">
        과정을 등록하면 템플릿대로 할 일이 자동 생성돼요. 장기/단기는 시작~종료일 일수(180일 이상 장기)로 자동 정해져요.
      </p>

      <div className="mt-6 flex flex-wrap items-center justify-between gap-4">
        <div role="group" aria-label="과정 구분" className="flex h-9 w-48 overflow-hidden rounded-lg bg-orange-600">
          {[
            { value: false, label: '진행 중' },
            { value: true, label: '보관됨' },
          ].map((t) => (
            <button
              key={t.label}
              type="button"
              aria-pressed={archived === t.value}
              onClick={() => {
                setNotice(null);
                setTabParam(t.value ? 'archived' : null);
              }}
              className={cn(
                'w-24 rounded-lg text-lg font-bold leading-7 cursor-pointer focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-white',
                archived === t.value ? 'bg-zinc-600 text-white' : 'text-red-400',
              )}
            >
              {t.label}
            </button>
          ))}
        </div>
        {/* 시안: 오른쪽 버튼은 탭보다 5px 아래 */}
        <div className="relative top-[5px] flex items-center gap-3">
          <Link to={paths.adminImport} className={darkButton}>
            CSV로 가져오기
          </Link>
          <button type="button" onClick={() => setForm({ mode: 'create', course: null })} className={`${button} bg-orange-600 text-white`}>
            과정 등록
          </button>
        </div>
      </div>

      {notice && (
        <p role="status" className="mt-4 text-base font-medium text-zinc-600 dark:text-greyscale-400">
          {notice}
        </p>
      )}
      {actionError && (
        <p role="alert" className="mt-4 text-base font-medium text-red-800 dark:text-red-300">
          {actionError instanceof ApiError ? actionError.message : '처리하지 못했어요. 잠시 뒤 다시 시도해 주세요.'}
        </p>
      )}

      <div className="mt-5">
        {courses.isPending ? (
          <LoadingState label="과정을 불러오는 중" />
        ) : courses.isError ? (
          <ErrorState title="과정 목록을 불러오지 못했어요." onRetry={() => void courses.refetch()} />
        ) : courses.data.items.length === 0 ? (
          <EmptyState title={archived ? '보관된 과정이 없어요.' : '등록된 과정이 없어요.'} />
        ) : (
          <DataTable className="table-fixed" caption={archived ? '보관된 과정' : '진행 중인 과정'} columns={columns} rows={courses.data.items} getRowKey={(c) => c.id} />
        )}
      </div>

      <CourseFormPanel
        mode={form?.mode ?? null}
        course={form?.course ?? null}
        defaultBusiness={selectedBusiness}
        onDone={(message) => {
          setForm(null);
          setNotice(message);
        }}
        onClose={() => setForm(null)}
      />
      <DeleteCourseDialog course={deleting} pending={remove.isPending} onConfirm={handleDelete} onClose={() => setDeleting(null)} />
    </div>
  );
}
