/** 문서의 사업 표시. business가 빈 문자열이면 모든 사업이 보는 공통 문서다 */
export function businessLabel(business: string) {
  return business === '' ? '공통' : business;
}
