import { clsx, type ClassValue } from 'clsx'
import { extendTailwindMerge } from 'tailwind-merge'

/**
 * `styles/tokens.css`의 글자 스타일(`text-head-bold-1` 등)은 tailwind-merge가 모르는 이름이라
 * 글자색(`text-white` 등)과 같은 묶음으로 보고 지워 버린다. 글자 크기 묶음으로 알려 둔다.
 */
const twMerge = extendTailwindMerge({
  extend: {
    classGroups: {
      'font-size': [
        {
          text: [
            'head-bold-1',
            'head-medium-1',
            'body-semibold-1',
            'body-semibold-2',
            'body-medium-1',
            'body-medium-2',
            'body-caption',
            'body-card',
            'kh1',
            'kh2',
            'kh3',
            'kh4',
            'k-body-large',
            'k-body-base',
            'k-body-small',
            'k-caption',
            'eh1',
            'eh2',
            'eh3',
            'eh4',
            'e-body-large',
            'e-body-base',
            'e-body-small',
            'e-caption',
          ],
        },
      ],
    },
  },
})

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs))
}
