import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { client, isAbort, messageOf, roleNames } from './api'
import type { Api, Session } from './api'
import { AskPage, DocumentsPage } from './SearchPages'
import { KnowledgePage } from './KnowledgePage'
import { UsersPage } from './UsersPage'
import './App.css'
function useRoute() {
 const [route,setRoute]=useState(location.pathname)
 useEffect(()=>{const pop=()=>setRoute(location.pathname);addEventListener('popstate',pop);return()=>removeEventListener('popstate',pop)},[])
 const navigate=(value:string)=>{history.pushState(null,'',value);setRoute(location.pathname)}
 return [route,navigate] as const
}
function DevelopmentLogin({api,done}:{api:Api;done:()=>void}) {
 const [users,setUsers]=useState<{key:string;name:string;role:keyof typeof roleNames;businesses:string[]}[]>([])
 const [key,setKey]=useState('');const [error,setError]=useState('');const [busy,setBusy]=useState(false)
 useEffect(()=>{const abort=new AbortController();api<{users:typeof users}>('/api/development/users',{signal:abort.signal}).then(data=>setUsers(data.users)).catch(e=>{if(!isAbort(e))setError(messageOf(e))});return()=>abort.abort()},[api])
 return <form onSubmit={async e=>{e.preventDefault();setBusy(true);setError('');try{await api('/api/development/login',{method:'POST',body:{key}});done()}catch(err){if(!isAbort(err))setError(messageOf(err))}finally{setBusy(false)}}}><label>합성 테스트 계정<select required value={key} onChange={e=>setKey(e.target.value)}><option value="">계정 선택</option>{users.map(u=><option key={u.key} value={u.key}>{u.name} · {roleNames[u.role]} · {u.businesses.join(', ')}</option>)}</select></label><button disabled={!key||busy}>{busy?'접속 확인 중':'개발 계정으로 접속'}</button>{error&&<p role="alert" className="error">{error}</p>}</form>
}
export default function App(){
 const [route,navigate]=useRoute();const [session,setSession]=useState<Session|null>(null);const [business,setBusiness]=useState('');const [loading,setLoading]=useState(true);const [error,setError]=useState('');const [locked,setLocked]=useState(false);const [version,setVersion]=useState(0)
 const logoutPending=useRef(false);const sessionRequest=useRef<AbortController|null>(null);const scope=useRef(new AbortController());const lastFingerprint=useRef('')
 const fingerprint=session?JSON.stringify([session.authenticated,session.user,session.csrf_token]):''
 const refresh=useCallback(async(force=false)=>{if(logoutPending.current&&!force)return;sessionRequest.current?.abort();const abort=new AbortController();sessionRequest.current=abort
 try{const response=await fetch('/api/session',{credentials:'same-origin',cache:'no-store',signal:abort.signal});if(!response.ok)throw new Error('세션을 확인하지 못했습니다.');const data:Session=await response.json();if(abort.signal.aborted)return
 const next=JSON.stringify([data.authenticated,data.user,data.csrf_token]);if(lastFingerprint.current!==next||scope.current.signal.aborted){scope.current.abort();scope.current=new AbortController();setVersion(v=>v+1);lastFingerprint.current=next}
 setSession(data);setBusiness(old=>data.user?.businesses.includes(old)?old:data.user?.businesses[0]||'');setLocked(false);setError('')
 }catch(e){if(!isAbort(e)){scope.current.abort();setLocked(true);setError(messageOf(e))}}finally{if(!abort.signal.aborted)setLoading(false)}},[])
 useEffect(()=>{void refresh();const timer=setInterval(()=>void refresh(),20000);const focus=()=>void refresh();addEventListener('focus',focus);return()=>{clearInterval(timer);removeEventListener('focus',focus);sessionRequest.current?.abort();scope.current.abort()}},[refresh])
 const api=useMemo(()=>client(session?.csrf_token,scope.current,()=>{scope.current.abort();setLocked(true);void refresh()}),[fingerprint,version,refresh])
 const user=session?.user
 const changeBusiness=(value:string)=>{scope.current.abort();scope.current=new AbortController();setVersion(v=>v+1);setBusiness(value)}
 const logout=async()=>{logoutPending.current=true;sessionRequest.current?.abort();const token=session?.csrf_token;scope.current.abort();scope.current=new AbortController();setLocked(true);setVersion(v=>v+1);setError('');try{await client(token,scope.current,()=>{})('/api/logout',{method:'POST',body:{}});setSession(null);navigate('/login');logoutPending.current=false;await refresh()}catch(e){if(!isAbort(e))setError('화면 정보는 지웠지만 서버 로그아웃은 확인하지 못했습니다. '+messageOf(e))}}
 if(loading)return <main className="landing"><p role="status">보안 세션을 확인하고 있습니다.</p></main>
 if(locked||!session)return <main className="landing"><h1>연결 확인이 필요합니다</h1><p role="alert">{error||'세션과 권한을 다시 확인하고 있습니다.'}</p><div className="actions"><button onClick={()=>{logoutPending.current=false;void refresh(true)}}>세션 다시 확인</button>{user&&<button className="secondary" onClick={()=>void logout()}>로그아웃 다시 시도</button>}</div></main>
 const development=session.auth_mode==='development';const banner=development&&<div className="dev-banner" role="note">개발 모드 · 합성 테스트 계정입니다. 실제 Google 인증이나 운영 권한 검증을 대신하지 않습니다.</div>
 if(!session.authenticated||!user)return <>{banner}<main className="landing login"><p className="eyebrow">TEAM PORTAL</p><h1>팀의 지식을<br/>한곳에서 확인하세요.</h1><p>승인된 사업의 등록 답변과 PDF 근거를 검색합니다. 답변을 새로 생성하지 않습니다.</p><section className="card"><h2>팀 계정으로 시작</h2>{session.notice&&<p className="notice">{session.notice}</p>}{development?<DevelopmentLogin api={api} done={()=>void refresh()}/>:session.google_configured?<a className="button" href="/auth/google/start">Google 계정으로 로그인</a>:<p role="alert" className="error">Google 로그인 설정이 없습니다. 운영자가 승인된 웹 OAuth 클라이언트를 설정해야 접속할 수 있습니다. 테스트 로그인으로 자동 전환하지 않습니다.</p>}<p className="muted">처음 접속한 계정은 관리자의 승인을 기다립니다.</p></section></main></>
 if(user.status!=='approved')return <>{banner}<main className="landing"><p className="eyebrow">승인 대기</p><h1>{user.name}님, 계정 승인을 기다리고 있습니다.</h1><p>관리자가 역할과 사업 권한을 승인한 후 질문과 문서를 사용할 수 있습니다.</p><p className="muted">{user.email}</p><div className="actions"><button onClick={()=>void refresh()}>승인 상태 확인</button><button className="secondary" onClick={()=>void logout()}>로그아웃</button></div></main></>
 const links=[{path:'/ask',label:'물어보기'},{path:'/documents',label:'자료실'},...(user.role==='admin'?[{path:'/admin/knowledge',label:'지식 관리'}]:[]),...(user.role!=='member'?[{path:'/admin/users',label:'사용자 승인'}]:[])]
 const active=route==='/login'||route==='/'?'/ask':route
 return <>{banner}<a className="skip-link" href="#main">본문으로 건너뛰기</a><header className="header"><a href="/ask" className="brand" onClick={e=>{e.preventDefault();navigate('/ask')}}>TEAM <span>PORTAL</span></a><div className="identity"><span><strong>{user.name}</strong> <span className="badge">{roleNames[user.role]}</span></span><label className="business-label">사업<select aria-label="현재 사업" value={business} onChange={e=>changeBusiness(e.target.value)}>{!user.businesses.length&&<option value="">권한 없음</option>}{user.businesses.map(value=><option key={value}>{value}</option>)}</select></label><button className="secondary" onClick={()=>void logout()}>로그아웃</button></div></header><div className="layout"><aside className="sidebar"><p className="nav-caption">WORKSPACE</p><nav aria-label="포털 메뉴">{links.map(link=><a key={link.path} href={link.path} aria-current={active===link.path?'page':undefined} onClick={e=>{e.preventDefault();navigate(link.path)}}>{link.label}</a>)}</nav><div className="sidebar-note"><strong>{session.nlp?.ready?'검색 사용 가능':'검색 준비 중'}</strong><p>{session.nlp?.updating?'등록 지식을 반영하고 있습니다.':'등록 답변과 PDF를 근거로 찾습니다.'}</p></div></aside><main id="main" key={version} className="main">{session.notice&&<p className="notice">{session.notice}</p>}{!business&&active!=='/admin/users'?<section className="card"><h1>사업 권한이 없습니다</h1><p>관리자에게 사용할 사업의 승인을 요청해주세요.</p></section>:active==='/ask'?<AskPage api={api} business={business} ready={session.nlp?.ready===true} navigate={navigate}/>:active==='/documents'?<DocumentsPage api={api} business={business}/>:active==='/admin/knowledge'&&user.role==='admin'?<KnowledgePage api={api} business={business}/>:active==='/admin/users'&&user.role!=='member'?<UsersPage api={api} me={user} refreshSession={refresh}/>:<section className="card"><h1>접근할 수 없거나 존재하지 않는 화면입니다</h1><button onClick={()=>navigate('/ask')}>물어보기로 이동</button></section>}</main></div><footer>팀 포털 · 질문 검색, 자료실 및 권한 관리</footer></>
}
