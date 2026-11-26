'use strict';
(() => {
  const $ = id => document.getElementById(id);
  const roleNames = {admin: '관리자', member: '일반 사용자', leader: '리더'};
  const state = {epoch: 0, controller: new AbortController(), me: null, users: [], business: '', authMode: '', health: null, knowledge: null, documents: [], result: null, logId: null, askSeq: 0, docSeq: 0, doc: null, page: 1, asking: false, job: null};
  function el(tag, text, className) { const node = document.createElement(tag); if (text != null) node.textContent = String(text); if (className) node.className = className; return node; }
  function replace(id, ...nodes) { $(id).replaceChildren(...nodes); }
  function message(id, text, tone) { const node = $(id); node.textContent = text || ''; node.hidden = !text; node.dataset.tone = tone || ''; }
  function errorText(error) { return error && error.message ? error.message : '요청을 처리하지 못했어요. 잠시 후 다시 시도해주세요.'; }
  function current(epoch) { return epoch === state.epoch; }
  function isAbort(error) { return error && error.name === 'AbortError'; }
  async function request(url, options = {}) {
    const headers = {Accept: 'application/json'};
    let body = options.body;
    if (body !== undefined && !(body instanceof FormData)) { headers['Content-Type'] = 'application/json'; body = JSON.stringify(body); }
    const response = await fetch(url, {method: options.method || 'GET', body, headers, credentials: 'same-origin', cache: 'no-store', signal: options.signal || state.controller.signal});
    let data; try { data = await response.json(); } catch (_) { throw new Error('서버 응답을 읽지 못했어요. 서비스가 실행 중인지 확인해주세요.'); }
    if (!response.ok) { const error = new Error(data.error && data.error.message || '요청을 처리하지 못했어요. 다시 시도해주세요.'); error.code = data.error && data.error.code; error.status = response.status; throw error; }
    if (options.expectedStatus && response.status !== options.expectedStatus) throw new Error('저장 작업 번호를 받지 못했어요. 저장 상태를 새로고침해주세요.');
    return data;
  }
  function businessQuery() { return '?business=' + encodeURIComponent(state.business); }
  function visible(row) { if (!row.business) return true; return String(row.business).split(';').map(value => value.trim()).includes(state.business); }
  function scopeOptions(select, value) { select.replaceChildren(new Option('현재 사업 · ' + state.business, state.business), new Option('공통 · 모든 허용 사업', '')); if (value === '') select.value = ''; else if (value) { if (value !== state.business) select.add(new Option('기존 공개 범위 · ' + value.split(';').join(', '), value)); select.value = value; } }
  function selection(select, rows, valueKey, labelKey, first) { select.replaceChildren(new Option(first, '')); rows.forEach(row => select.add(new Option(String(row[labelKey] || row[valueKey]), String(row[valueKey])))); }
  function activeChanged() { $('ask-submit').disabled = state.asking || !state.me || state.health && state.health.ready === false; $('ask-submit').textContent = state.asking ? '찾고 있어요' : '답변 찾기 ↗'; document.querySelectorAll('#examples button').forEach(button => { button.disabled = $('ask-submit').disabled; }); }
  function clearViewer() { state.doc = null; state.docSeq++; $('pdf-frame').removeAttribute('src'); $('document-open').removeAttribute('href'); $('viewer-content').hidden = true; $('viewer-empty').hidden = false; replace('document-text'); ['document-title','document-meta','page-total'].forEach(id => replace(id)); $('document-page').value = '1'; message('viewer-status', ''); }
  function clearContext() {
    state.controller.abort(); state.controller = new AbortController(); state.epoch++; state.askSeq++; state.asking = false; state.result = null; state.logId = null; state.knowledge = null; state.documents = []; state.job = null;
    $('question').value = ''; $('search-mode').value = 'auto'; $('result').removeAttribute('aria-busy'); clearViewer();
    replace('result', el('p', '검색 결과', 'eyebrow'), heading('질문을 기다리고 있어요.'), el('p', '답변과 함께 확인할 수 있는 근거를 보여드릴게요.', 'muted'));
    replace('examples'); replace('documents'); replace('inbox'); $('inbox-count').textContent = '';
    document.querySelectorAll('.admin-form').forEach(form => form.reset()); setQACategoryMode('new');
    ['qa-existing','qa-document','example-existing','example-intent','intent-existing','qa-intents','intent-targets'].forEach(id => replace(id)); renderQASources();
    message('admin-status', ''); message('admin-job', ''); message('notice', ''); setAdminBusy(false); setTab('ask'); activeChanged();
  }
  function heading(text) { const node = el('h3', text); node.id = 'result-heading'; return node; }
  function setTab(name) {
    if (name === 'admin' && (!state.me || state.me.role !== 'admin')) return;
    ['ask','documents','admin'].forEach(key => { const active = key === name; $('panel-' + key).hidden = !active; $('tab-' + key).setAttribute('aria-selected', String(active)); $('tab-' + key).tabIndex = active ? 0 : -1; });
  }
  document.querySelectorAll('[role="tab"]').forEach(tab => {
    tab.addEventListener('click', () => setTab(tab.id.replace('tab-', '')));
    tab.addEventListener('keydown', event => { const keys = ['ArrowLeft','ArrowRight','Home','End']; if (!keys.includes(event.key)) return; event.preventDefault(); const tabs = Array.from(document.querySelectorAll('[role="tab"]')).filter(item => !item.hidden); const index = tabs.indexOf(tab); const next = event.key === 'Home' ? 0 : event.key === 'End' ? tabs.length - 1 : (index + (event.key === 'ArrowRight' ? 1 : -1) + tabs.length) % tabs.length; tabs[next].focus(); tabs[next].click(); });
  });
  async function refreshHealth() {
    let again = false;
    try { const data = await request('/api/health'); state.health = data; const ready = data.ready === true; $('health').textContent = (ready ? (data.updating ? '지식을 반영하고 있어요' : 'AI 검색 준비 완료') : '검색 준비 중') + (data.message ? ' · ' + data.message : ''); $('health').dataset.tone = ready ? 'success' : 'warning'; again = !ready || data.updating; }
    catch (error) { if (!isAbort(error)) { $('health').textContent = '검색 서비스에 연결하지 못했어요'; $('health').dataset.tone = 'error'; again = true; } }
    activeChanged(); window.setTimeout(refreshHealth, again ? 3000 : 15000);
  }
  function renderIdentity() {
    const logged = !!state.me; $('workspace').hidden = !logged; $('identity-panel').classList.toggle('compact', logged); $('login-form').hidden = !state.users.length;
    $('identity-title').textContent = logged ? '계정과 사업을 바꾸며 확인할 수 있어요.' : '내가 볼 수 있는 안내부터.';
    $('auth-note').textContent = state.authMode === 'demo' || state.users.length ? '테스트용 계정과 예시 데이터로 실제 AI 검색을 확인하는 화면입니다.' : logged ? '연결된 서비스에서 확인한 계정으로 사용 중이에요.' : '연결된 서비스의 로그인이 필요해요. 관리자에게 접속 방법을 확인해주세요.';
    if (!logged) return;
    $('session-name').textContent = state.me.name || state.me.id; $('session-role').textContent = roleNames[state.me.role] || '사용자'; $('session-mode').textContent = state.authMode === 'demo' ? '테스트 계정' : '연결된 계정'; $('tab-admin').hidden = state.me.role !== 'admin';
    $('footer-note').textContent = state.authMode === 'demo' ? '테스트 계정과 예시 데이터를 사용하지만, 답변은 실행 중인 AI가 등록 지식과 PDF에서 실제로 검색합니다. 전체 포털이나 Google 로그인은 이 모듈의 범위가 아닙니다.' : '등록된 답변과 PDF에서 찾는 AI 검색 모듈입니다. 표시된 근거를 확인해주세요.';
  }
  async function acceptSession(data) {
    clearContext(); state.me = data.user || null; state.authMode = data.auth_mode || (state.users.length ? 'demo' : 'portal');
    const businesses = Array.isArray(data.businesses) ? data.businesses : state.me && state.me.businesses || [];
    $('business').replaceChildren(...businesses.map(value => new Option(value, value))); state.business = businesses[0] || ''; renderIdentity(); activeChanged();
    if (!state.me) return;
    if (!state.business) { $('workspace').hidden = true; message('notice', '사용할 수 있는 사업이 없어요. 관리자에게 계정의 사업 권한을 확인해주세요.', 'error'); return; }
    await loadContext();
  }
  async function loadContext() { await Promise.allSettled([loadExamples(), loadDocuments(), state.me && state.me.role === 'admin' ? loadAdmin() : Promise.resolve()]); }
  $('business').addEventListener('change', async () => { const pending = state.job; const business = $('business').value; clearContext(); state.business = business; const epoch = state.epoch; await loadContext(); if (current(epoch) && pending && pending.id && state.me && state.me.role === 'admin') watchJob(pending.id, epoch); });
  function describeDemo() { const user = state.users.find(item => item.id === $('demo-user').value); $('demo-description').textContent = user ? '테스트 계정 · ' + (roleNames[user.role] || user.role) + ' (' + user.role + ') · ' + (user.businesses || []).join(', ') : '실제 Google 계정 없이 역할별 동작을 확인하는 테스트 계정이에요.'; }
  $('demo-user').addEventListener('change', describeDemo);
  $('login-form').addEventListener('submit', async event => {
    event.preventDefault(); const userId = $('demo-user').value; if (!userId) return;
    clearContext(); state.me = null; $('workspace').hidden = true; const epoch = state.epoch; const button = event.submitter; if (button) button.disabled = true;
    try { const data = await request('/api/demo/login', {method: 'POST', body: {user_id: userId}}); if (current(epoch)) await acceptSession(data); }
    catch (error) { if (current(epoch) && !isAbort(error)) message('notice', errorText(error), 'error'); }
    finally { if (button) button.disabled = false; }
  });
  $('logout').addEventListener('click', async () => { clearContext(); state.me = null; renderIdentity(); try { await request('/api/logout', {method: 'POST', body: {}}); } catch (error) { if (!isAbort(error)) message('notice', '화면의 정보를 지웠지만 로그아웃을 확인하지 못했어요. ' + errorText(error), 'error'); } });
  async function loadExamples() {
    const epoch = state.epoch; replace('examples', el('p', '예시 질문을 가져오고 있어요.', 'loading'));
    try { const data = await request('/api/examples' + businessQuery()); if (!current(epoch)) return; replace('examples'); const examples = Array.isArray(data.examples) ? data.examples : []; if (!examples.length) { replace('examples', el('p', '아직 등록된 예시가 없어요. 위에 질문을 직접 적어주세요.', 'hint')); return; }
      examples.forEach(example => { const button = el('button', example.label || example.question); button.type = 'button'; button.addEventListener('click', () => { $('question').value = example.question; $('search-mode').value = 'auto'; submitQuestion(example.example_id); }); $('examples').append(button); }); activeChanged();
    } catch (error) { if (!current(epoch) || isAbort(error)) return; const retry = el('button', '예시 다시 불러오기', 'quiet'); retry.type = 'button'; retry.addEventListener('click', loadExamples); replace('examples', el('p', errorText(error), 'hint'), retry); }
  }
  async function submitQuestion(exampleId) {
    if (state.asking || !state.me) return; const question = $('question').value.trim(); if (!question) { $('question').focus(); return; }
    const epoch = state.epoch; const seq = ++state.askSeq; state.asking = true; state.logId = null; state.result = null; activeChanged(); $('result').setAttribute('aria-busy', 'true'); replace('result', heading('등록된 지식에서 찾고 있어요.'), el('p', '답변과 문서의 근거를 확인하고 있어요.', 'loading'));
    try { const data = await request('/api/ask', {method: 'POST', body: {question, business: state.business, mode: $('search-mode').value, ...(exampleId ? {example_id: exampleId} : {})}}); if (!current(epoch) || seq !== state.askSeq) return; renderResult(data); }
    catch (error) { if (current(epoch) && seq === state.askSeq && !isAbort(error)) replace('result', heading('검색을 마치지 못했어요.'), el('p', errorText(error), 'notice')); }
    finally { if (current(epoch) && seq === state.askSeq) { state.asking = false; $('result').removeAttribute('aria-busy'); activeChanged(); } }
  }
  $('ask-form').addEventListener('submit', event => { event.preventDefault(); void submitQuestion(); });
  function safeInternal(value) { if (typeof value !== 'string' || !value.trim()) return null; try { const url = new URL(value, location.href); return url.origin === location.origin && (url.protocol === 'http:' || url.protocol === 'https:') ? url : null; } catch (_) { return null; } }
  function sourceURL(source) { const expected = '/api/documents/' + encodeURIComponent(source.document_id) + '/file'; const url = safeInternal(source.url || expected); if (!url || url.pathname !== expected) return null; url.searchParams.set('business', state.business); url.hash = 'page=' + Math.max(1, Number(source.page) || 1); return url.href; }
  function renderResult(data) {
    state.result = data; state.logId = data.log_id == null ? null : data.log_id; replace('result'); $('result').append(el('p', data.kind === 'privacy_warning' ? '개인정보 보호' : '검색 결과', 'eyebrow'));
    if (data.kind === 'privacy_warning') { $('question').value = ''; $('result').append(heading('개인정보를 빼고 다시 물어봐주세요.'), el('p', data.message, 'result-message')); if (data.question) $('result').append(el('p', data.question, 'muted')); }
    else if (data.kind === 'answer' && data.answer) {
      $('result').append(el('span', data.answer.mode === 'document_quote' ? 'PDF 원문 인용' : '등록된 답변', 'pill'), heading(data.answer.title || '찾은 답변'), el('div', data.answer.text || '', 'answer-text'));
      if (data.message) $('result').append(el('p', data.message, 'hint'));
      if (Array.isArray(data.answer.sources) && data.answer.sources.length) { const sources = el('section', null, 'sources'); sources.append(el('h4', '답변의 근거')); data.answer.sources.forEach(source => { const box = el('div', null, 'source'); const url = sourceURL(source); if (url) { const button = el('button', (source.title || '근거 문서') + ' · ' + source.page + '쪽 보기'); button.type = 'button'; button.addEventListener('click', () => { setTab('documents'); openDocument({id: source.document_id, title: source.title}, source.page); $('tab-documents').focus(); }); box.append(button); const link = el('a', '새 탭', 'text-link'); link.href = url; link.target = '_blank'; link.rel = 'noopener'; link.style.marginLeft = '12px'; box.append(link); } else box.append(el('p', '열 수 있는 문서 주소를 확인하지 못했어요.', 'hint')); if (source.quote) box.append(el('blockquote', source.quote)); sources.append(box); }); $('result').append(sources); }
    } else if (data.kind === 'candidates') {
      $('result').append(heading('어떤 안내를 찾고 계신가요?'), el('p', data.message || '아래에서 가까운 내용을 골라주세요.', 'result-message')); const choices = el('div', null, 'candidates'); (data.candidates || []).slice(0, 3).forEach(candidate => { const button = el('button', candidate.label); button.type = 'button'; button.disabled = state.logId == null; button.addEventListener('click', () => selectCandidate(candidate, choices)); choices.append(button); }); $('result').append(choices);
    } else if (data.kind === 'screen') {
      $('result').append(heading('연결된 안내를 확인해주세요.'), el('p', data.message || '', 'result-message')); const url = data.screen && data.screen.available ? safeInternal(data.screen.path) : null; if (url) { const link = el('a', data.screen.label || '연결된 화면 열기', 'text-link'); link.href = url.href; $('result').append(link); } else $('result').append(el('p', '이 모듈에 연결된 화면이 아직 없어요.', 'hint'));
    } else { $('result').append(heading('확실한 답변을 찾지 못했어요.'), el('p', data.message || '질문을 조금 더 구체적으로 적거나 문서에서 직접 확인해주세요.', 'result-message')); }
    if (data.kind !== 'privacy_warning' && state.logId != null) {
      const feedback = el('div', null, 'feedback'); const button = el('button', data.kind === 'no_answer' ? '담당자에게 확인 요청' : '도움이 되지 않았어요', 'quiet'); button.type = 'button'; const note = el('p', '알려주시면 담당자가 질문을 확인할 수 있어요.', 'hint'); const logId = state.logId; button.addEventListener('click', async () => { const epoch = state.epoch; button.disabled = true; try { await request('/api/ask/' + encodeURIComponent(logId) + '/no-answer', {method: 'POST', body: {}}); if (!current(epoch)) return; note.textContent = '담당자에게 전달했어요. 확인 후 안내를 보완할 수 있어요.'; button.textContent = '전달 완료'; } catch (error) { if (!current(epoch) || isAbort(error)) return; note.textContent = errorText(error); button.disabled = false; } }); feedback.append(button, note); $('result').append(feedback);
    }
    if (Array.isArray(data.trace) && data.trace.length) { const details = el('details', null, 'trace'); details.append(el('summary', '실제로 거친 검색 과정')); const list = el('ol'); data.trace.forEach(step => { const item = el('li'); item.append(el('strong', step.title || ''), el('p', step.detail || '')); list.append(item); }); details.append(list); $('result').append(details); }
  }
  async function selectCandidate(candidate, choices) {
    const epoch = state.epoch; const seq = ++state.askSeq; const logId = state.logId; choices.querySelectorAll('button').forEach(button => { button.disabled = true; }); state.asking = true; activeChanged(); const status = el('p', '선택한 안내를 확인하고 있어요.', 'loading'); choices.after(status);
    try { const payload = {intent_key: candidate.intent_key}; if (candidate.qa_key) payload.qa_key = candidate.qa_key; const data = await request('/api/ask/' + encodeURIComponent(logId) + '/select', {method: 'POST', body: payload}); if (current(epoch) && seq === state.askSeq) renderResult(data); }
    catch (error) { if (current(epoch) && !isAbort(error)) { status.className = 'notice'; status.textContent = errorText(error); choices.querySelectorAll('button').forEach(button => { button.disabled = false; }); } }
    finally { if (current(epoch) && seq === state.askSeq) { state.asking = false; activeChanged(); } }
  }
  async function loadDocuments() {
    const epoch = state.epoch; replace('documents', el('p', '문서 목록을 가져오고 있어요.', 'loading'));
    try { const data = await request('/api/documents' + businessQuery()); if (!current(epoch)) return; state.documents = Array.isArray(data.documents) ? data.documents : []; renderDocuments(); }
    catch (error) { if (current(epoch) && !isAbort(error)) replace('documents', el('p', errorText(error), 'notice')); }
  }
  function renderDocuments() { replace('documents'); if (!state.documents.length) { replace('documents', el('p', '현재 사업에서 볼 수 있는 문서가 없어요.', 'empty')); return; } state.documents.forEach(doc => { const button = el('button', null, 'document-item'); button.type = 'button'; button.setAttribute('aria-pressed', String(!!state.doc && state.doc.id === doc.id)); button.append(el('strong', doc.title), el('span', (doc.page_count || 0) + '쪽 · ' + (doc.status === 'no_text' ? '스캔 문서 · 글 검색 불가' : 'PDF 문서'))); button.addEventListener('click', () => openDocument(doc, 1)); $('documents').append(button); }); }
  async function openDocument(doc, page) {
    const epoch = state.epoch; const seq = ++state.docSeq; state.doc = doc; state.page = Math.max(1, Number(page) || 1); $('viewer-empty').hidden = true; $('viewer-content').hidden = false; $('document-title').textContent = doc.title || '문서'; $('document-meta').textContent = ''; $('document-page').value = state.page; $('document-page').removeAttribute('max'); $('pdf-frame').removeAttribute('src'); $('document-open').removeAttribute('href'); $('document-text').textContent = ''; $('page-prev').disabled = true; $('page-next').disabled = true; message('viewer-status', '페이지를 가져오고 있어요.'); renderDocuments();
    try { const data = await request('/api/documents/' + encodeURIComponent(doc.id) + '/pages/' + state.page + businessQuery()); if (!current(epoch) || seq !== state.docSeq) return; state.doc = {...doc, page_count: data.page_count, status: data.status}; state.page = Number(data.page); $('document-title').textContent = data.title || doc.title; $('document-page').value = state.page; $('document-page').max = data.page_count; $('page-total').textContent = '/ ' + data.page_count; $('document-meta').textContent = data.status === 'no_text' ? '스캔 문서예요. PDF는 볼 수 있지만 추출된 글은 없어요.' : 'PDF와 추출된 글을 함께 확인하세요.'; $('document-text').textContent = data.text || '이 페이지에는 추출된 글이 없어요. PDF 원본을 확인해주세요.'; const url = sourceURL({document_id: doc.id, page: state.page}); if (url) { $('pdf-frame').src = url; $('document-open').href = url; } $('page-prev').disabled = state.page <= 1; $('page-next').disabled = state.page >= data.page_count; message('viewer-status', ''); }
    catch (error) { if (current(epoch) && seq === state.docSeq && !isAbort(error)) message('viewer-status', errorText(error), 'error'); }
  }
  $('page-form').addEventListener('submit', event => { event.preventDefault(); if (state.doc && $('page-form').reportValidity()) openDocument(state.doc, Number($('document-page').value)); });
  $('page-prev').addEventListener('click', () => { if (state.doc && state.page > 1) openDocument(state.doc, state.page - 1); });
  $('page-next').addEventListener('click', () => { if (state.doc && state.page < state.doc.page_count) openDocument(state.doc, state.page + 1); });
  $('reload-documents').addEventListener('click', loadDocuments);
  function knowledgeRows(key) { return (state.knowledge && state.knowledge[key] || []).filter(visible); }
  function checkChoices(id, rows, values, type = 'checkbox', name = id) { replace(id); rows.forEach(row => { const label = el('label', null, 'check'); const input = document.createElement('input'); input.type = type; input.name = name; input.value = String(row.value); input.checked = values.includes(String(row.value)); label.append(input, document.createTextNode(row.label)); $(id).append(label); }); if (!rows.length) $(id).append(el('p', '먼저 연결할 지식을 등록해주세요.', 'hint')); }
  function checked(id) { return Array.from($(id).querySelectorAll('input:checked')).map(input => input.value); }
  async function loadAdmin() {
    if (!state.me || state.me.role !== 'admin') return; const epoch = state.epoch; setAdminBusy(true); message('admin-status', '관리할 지식을 가져오고 있어요.');
    try { const [knowledge, inbox] = await Promise.all([request('/api/admin/knowledge'), request('/api/admin/questions')]); if (!current(epoch)) return; state.knowledge = knowledge; renderAdmin(); renderInbox(inbox.questions || []); message('admin-status', ''); setAdminBusy(!!state.job); }
    catch (error) { if (current(epoch) && !isAbort(error)) message('admin-status', errorText(error), 'error'); }
  }
  function renderAdmin() {
    document.querySelectorAll('.scope-select').forEach(select => scopeOptions(select)); const qa = knowledgeRows('qa'); const intents = knowledgeRows('intents'); const keys = new Set(intents.map(item => item.intent_key));
    selection($('qa-existing'), qa, 'qa_key', 'question', '새 답변 만들기'); selection($('intent-existing'), intents, 'intent_key', 'name', '새 분류 만들기'); selection($('example-existing'), (state.knowledge.examples || []).filter(item => keys.has(item.intent_key)), 'id', 'example', '새 예시 만들기'); selection($('example-intent'), intents, 'intent_key', 'name', '분류 선택');
    ['qa','intent','example'].forEach(resetEditor); const settings = state.knowledge.settings || {}; $('settings-form').querySelectorAll('input[name]').forEach(input => { input.value = settings[input.name] == null ? '' : settings[input.name]; });
  }
  function resetEditor(kind) {
    if (kind === 'qa') { $('qa-question').value = ''; $('qa-answer').value = ''; $('qa-document').value = ''; $('qa-page').value = '1'; $('qa-add-example').checked = true; $('qa-active').checked = true; $('qa-new-intent-name').value = ''; scopeOptions($('qa-business')); renderQASources(); renderQAIntents([]); setQACategoryMode('new'); }
    if (kind === 'intent') { $('intent-name').value = ''; $('intent-type').value = 'QA'; $('intent-active').checked = true; scopeOptions($('intent-business')); renderTargets([]); }
    if (kind === 'example') { $('example-text').value = ''; $('example-intent').value = ''; $('example-active').checked = true; }
  }
  function qaSourceScopeAllows(qaBusiness, sourceBusiness) {
  const scopes = value => new Set(String(value || '').split(';').map(part => part.trim()).filter(Boolean));
  const qaScopes = scopes(qaBusiness); const sourceScopes = scopes(sourceBusiness);
  return sourceScopes.size === 0 || qaScopes.size > 0 && Array.from(qaScopes).every(scope => sourceScopes.has(scope));
}
  function qaSourcePageIsValid(page, pageCount) {
  return Number.isInteger(page) && Number.isInteger(pageCount) && page >= 1 && page <= pageCount;
}
  function qaSourceDocuments() {
    return knowledgeRows('documents').filter(doc => doc.active !== false && qaSourcePageIsValid(1, Number(doc.page_count)) && qaSourceScopeAllows($('qa-business').value, doc.business));
  }
  function renderQASources(selectedId = $('qa-document').value) {
    const docs = qaSourceDocuments();
    const prompt = new Option('근거 문서를 선택하세요', ''); prompt.disabled = true; prompt.selected = true;
    $('qa-document').replaceChildren(prompt, ...docs.map(doc => new Option(doc.title, doc.id)));
    if (docs.some(doc => doc.id === selectedId)) $('qa-document').value = selectedId;
    else { $('qa-document').value = ''; $('qa-page').value = '1'; }
    updateQASourcePage();
  }
  function updateQASourcePage() {
    const docs = qaSourceDocuments(); const selected = docs.find(doc => doc.id === $('qa-document').value);
    if (selected) $('qa-page').max = String(selected.page_count); else $('qa-page').removeAttribute('max');
    const scopeHelp = $('qa-business').value ? '이 답변을 볼 수 있는 모든 사업에서 열 수 있는 문서나 공통 문서를 골라주세요.' : '공통 답변은 공통 문서만 근거로 쓸 수 있어요.';
    $('qa-source-help').textContent = !docs.length ? scopeHelp + ' 맞는 문서가 없다면 아래 PDF 문서 추가에서 공개 범위를 확인하고 PDF를 먼저 올려주세요.' : scopeHelp + (selected ? ' 근거 페이지는 1쪽부터 ' + selected.page_count + '쪽 사이로 적어주세요.' : ' 근거 문서와 답변을 확인할 수 있는 페이지를 꼭 골라주세요.');
  }
  function validateQASource() {
    const source = knowledgeRows('documents').find(doc => doc.id === $('qa-document').value && doc.active !== false);
    if (!source) { $('qa-document').focus(); throw new Error('근거 문서를 선택해주세요. 문서가 없다면 PDF 문서 추가에서 먼저 올려주세요.'); }
    if (!qaSourceScopeAllows($('qa-business').value, source.business)) { $('qa-document').focus(); throw new Error('답변의 공개 범위에서 볼 수 있는 문서가 아니에요. 공통 답변에는 공통 문서만 연결하고, 사업별 답변에는 해당 사업에서 함께 볼 수 있는 문서를 골라주세요.'); }
    const page = Number($('qa-page').value);
    if (!qaSourcePageIsValid(page, Number(source.page_count))) { $('qa-page').focus(); throw new Error('근거 페이지를 1부터 문서의 전체 페이지 수 사이의 정수로 적어주세요.'); }
    return {source_doc_id: source.id, source_page: page};
  }
  $('qa-document').addEventListener('change', () => { $('qa-page').value = '1'; updateQASourcePage(); });
  function setQACategoryMode(mode) {
    const creating = mode === 'new';
    $('qa-category-new').checked = creating; $('qa-category-existing').checked = !creating;
    $('qa-new-category').hidden = !creating; $('qa-existing-category').hidden = creating;
    $('qa-new-intent-name').disabled = !creating; $('qa-new-intent-name').required = creating;
    $('qa-intents').querySelectorAll('input').forEach(input => { input.disabled = creating; });
    $('qa-add-example').disabled = creating;
  }
  ['qa-category-existing', 'qa-category-new'].forEach(id => $(id).addEventListener('change', () => setQACategoryMode($(id).value)));
  function renderQAIntents(values) {
    const scope = $('qa-business').value;
    const intents = knowledgeRows('intents').filter(item => item.target_type === 'QA' && (!item.business || item.business === scope));
    checkChoices('qa-intents', intents.map(item => ({value: item.intent_key, label: item.name})), values);
    if (!intents.length) replace('qa-intents', el('p', '연결할 질문 종류가 없어요. 새 질문 종류 만들기를 선택해주세요.', 'hint'));
    setQACategoryMode($('qa-category-new').checked ? 'new' : 'existing');
  }
  function renderTargets(values) {
    if (!state.knowledge) return; const type = $('intent-type').value; const scope = $('intent-business').value; let rows;
    if (type === 'QA') rows = knowledgeRows('qa').filter(item => !item.business || item.business === scope).map(item => ({value: item.qa_key, label: item.question}));
    else if (type === 'DOC') rows = knowledgeRows('documents').filter(item => !item.business || item.business === scope).map(item => ({value: item.id, label: item.title}));
    else rows = Object.keys(state.knowledge.settings.screen_routes || {}).map(key => ({value: key, label: key}));
    checkChoices('intent-targets', rows, values, type === 'QA' ? 'checkbox' : 'radio', 'intent-target');
  }
  $('qa-business').addEventListener('change', () => { renderQAIntents([]); renderQASources(); }); $('intent-type').addEventListener('change', () => renderTargets([])); $('intent-business').addEventListener('change', () => renderTargets([]));
  $('qa-existing').addEventListener('change', () => { const row = knowledgeRows('qa').find(item => item.qa_key === $('qa-existing').value); resetEditor('qa'); if (!row) return; $('qa-question').value = row.question; $('qa-answer').value = row.answer; scopeOptions($('qa-business'), row.business); renderQASources(row.source_doc_id); $('qa-page').value = row.source_page || 1; updateQASourcePage(); $('qa-active').checked = row.active !== false; renderQAIntents(knowledgeRows('intents').filter(item => (item.qa_keys || []).includes(row.qa_key) || item.target === row.qa_key).map(item => item.intent_key)); setQACategoryMode('existing'); });
  $('intent-existing').addEventListener('change', () => { const row = knowledgeRows('intents').find(item => item.intent_key === $('intent-existing').value); resetEditor('intent'); if (!row) return; $('intent-name').value = row.name; scopeOptions($('intent-business'), row.business); $('intent-type').value = row.target_type; $('intent-active').checked = row.active !== false; renderTargets(row.target_type === 'QA' ? row.qa_keys || [row.target] : [row.target]); });
  $('example-existing').addEventListener('change', () => { const row = (state.knowledge.examples || []).find(item => item.id === $('example-existing').value); resetEditor('example'); if (!row) return; $('example-text').value = row.example; $('example-intent').value = row.intent_key; $('example-active').checked = row.active !== false; });
  function renderInbox(questions) {
    const rows = questions.filter(row => row.business === state.business && !row.resolved); $('inbox-count').textContent = rows.length + '개'; replace('inbox'); if (!rows.length) { $('inbox').append(el('p', '현재 사업에는 확인을 기다리는 질문이 없어요.', 'empty')); return; }
    rows.forEach(row => { const box = el('article', null, 'inbox-row'); const date = new Date(row.created_at); box.append(el('small', (Number.isNaN(date.getTime()) ? '' : date.toLocaleString('ko-KR')) + ' · ' + (row.reported_no_answer ? '도움이 되지 않음' : '답변 없음')), el('p', row.question)); const actions = el('div', null, 'row-actions'); const fill = el('button', '이 질문으로 답변 등록', 'quiet'); fill.type = 'button'; fill.addEventListener('click', () => { if (state.job) { message('admin-status', '지금 진행 중인 저장이 끝나면 답변을 등록해주세요.'); return; } $('qa-existing').value = ''; resetEditor('qa'); $('qa-question').value = row.question; scopeOptions($('qa-business'), row.business); renderQASources(); renderQAIntents([]); setQACategoryMode('new'); $('qa-form').closest('details').open = true; $('qa-answer').focus(); message('admin-status', '질문과 사업을 옮겨두었어요. 답변과 근거를 적고, 새 질문 종류 이름을 정하거나 기존 종류를 골라 한 번 저장하세요. 저장 완료 후 다시 질문해보고 처리 완료로 바꿔주세요.'); }); const resolve = el('button', '처리 완료', 'quiet'); resolve.type = 'button'; resolve.addEventListener('click', async () => { const epoch = state.epoch; resolve.disabled = true; try { await request('/api/admin/questions/' + encodeURIComponent(row.id) + '/resolve', {method: 'POST', body: {}}); if (current(epoch)) await loadAdmin(); } catch (error) { if (current(epoch) && !isAbort(error)) { message('admin-status', errorText(error), 'error'); resolve.disabled = false; } } }); actions.append(fill, resolve); box.append(actions); $('inbox').append(box); });
  }
  function setAdminBusy(busy) { document.querySelectorAll('.admin-form fieldset').forEach(fieldset => { fieldset.disabled = busy; }); }
  async function saveJob(endpoint, payload, method = 'POST') {
    if (state.job || !state.me || state.me.role !== 'admin' || !state.knowledge) return; const epoch = state.epoch; state.job = {id: null}; setAdminBusy(true); message('admin-status', ''); message('admin-job', '저장 요청을 보내고 있어요.');
    try { const data = await request(endpoint, {method, body: payload, expectedStatus: 202}); if (!current(epoch)) return; if (!data.job_id) throw new Error('서버가 저장 작업 번호를 보내지 않았어요.'); await watchJob(data.job_id, epoch); }
    catch (error) { if (current(epoch) && !isAbort(error)) { state.job = null; setAdminBusy(false); message('admin-job', ''); message('admin-status', errorText(error), 'error'); } }
  }
  async function watchJob(id, epoch) {
    state.job = {id}; setAdminBusy(true);
    while (current(epoch) && state.me && state.me.role === 'admin') {
      try { const job = await request('/api/admin/jobs/' + encodeURIComponent(id)); if (!current(epoch)) return; replace('admin-job', el('strong', ({queued: '저장 순서를 기다리고 있어요.', running: '새 지식을 검색에 반영하고 있어요.', done: '저장하고 검색에 반영했어요.', error: '저장을 마치지 못했어요.'})[job.status] || '서버의 저장 상태를 확인하고 있어요.'), el('p', job.message || '')); $('admin-job').hidden = false;
        if (job.status === 'done') { await Promise.allSettled([loadAdmin(), loadExamples(), loadDocuments()]); if (current(epoch)) { state.job = null; setAdminBusy(!state.knowledge); if (state.knowledge) message('admin-status', '새 지식으로 다시 질문해보세요. 이미 표시된 답변은 이전 검색 결과예요.', 'success'); } return; }
        if (job.status === 'error') { state.job = null; setAdminBusy(false); message('admin-status', job.error && (job.error.message || typeof job.error === 'string' && job.error) || job.message || '변경 전 지식은 그대로 사용할 수 있어요. 내용을 확인하고 다시 저장해주세요.', 'error'); return; }
      } catch (error) { if (!current(epoch) || isAbort(error)) return; message('admin-job', '저장 상태를 아직 확인하지 못했어요. 자동으로 다시 확인합니다. ' + errorText(error)); }
      await new Promise(resolve => window.setTimeout(resolve, 1500));
    }
  }
  function onAdminSubmit(id, handler) { $(id).addEventListener('submit', event => { event.preventDefault(); if (!$(id).reportValidity() || state.job || !state.knowledge) return; try { handler(); } catch (error) { message('admin-status', errorText(error), 'error'); } }); }
  onAdminSubmit('qa-form', () => {
    const source = validateQASource();
    const creatingCategory = $('qa-category-new').checked;
    const intentKeys = creatingCategory ? [] : checked('qa-intents');
    const newIntentName = $('qa-new-intent-name').value.trim();
    if (creatingCategory && !newIntentName) { $('qa-new-intent-name').focus(); throw new Error('새 질문 종류 이름을 적어주세요.'); }
    if (!creatingCategory && !$('qa-existing').value && !intentKeys.length) throw new Error('기존 질문 종류를 고르거나 새 질문 종류를 만들어주세요.');
    const payload = {business: $('qa-business').value, question: $('qa-question').value.trim(), answer: $('qa-answer').value.trim(), source_doc_id: source.source_doc_id, source_page: source.source_page, intent_keys: intentKeys, add_example: creatingCategory || $('qa-add-example').checked, active: $('qa-active').checked};
    if (creatingCategory) payload.new_intent_name = newIntentName;
    if ($('qa-existing').value) payload.qa_key = $('qa-existing').value;
    saveJob('/api/admin/qa', payload);
  });
  onAdminSubmit('intent-form', () => { const targets = checked('intent-targets'); if (!targets.length) throw new Error('이 분류가 연결할 답변이나 문서를 골라주세요. 연결된 화면이 없다면 먼저 서버 설정이 필요해요.'); const type = $('intent-type').value; const payload = {name: $('intent-name').value.trim(), business: $('intent-business').value, target_type: type, target: targets[0], qa_keys: type === 'QA' ? targets : [], active: $('intent-active').checked}; if ($('intent-existing').value) payload.intent_key = $('intent-existing').value; saveJob('/api/admin/intents', payload); });
  onAdminSubmit('example-form', () => { const payload = {intent_key: $('example-intent').value, example: $('example-text').value.trim(), active: $('example-active').checked}; if ($('example-existing').value) payload.id = $('example-existing').value; saveJob('/api/admin/examples', payload); });
  onAdminSubmit('upload-form', () => { const file = $('upload-file').files[0]; if (!file || !/\.pdf$/i.test(file.name)) throw new Error('PDF 파일을 골라주세요.'); const body = new FormData(); body.append('file', file); body.append('title', $('upload-title').value.trim()); body.append('business', $('upload-business').value); saveJob('/api/admin/documents', body); });
  onAdminSubmit('settings-form', () => { const payload = {}; $('settings-form').querySelectorAll('input[name]').forEach(input => { payload[input.name] = Number(input.value); }); if (payload.answer_threshold < payload.no_answer_threshold) throw new Error('바로 답할 기준은 다시 확인할 기준보다 크거나 같아야 해요.'); saveJob('/api/admin/settings', payload, 'PATCH'); });
  $('reload-admin').addEventListener('click', () => { if (!state.job) loadAdmin(); });
  async function start() {
    refreshHealth();
    const results = await Promise.allSettled([request('/api/demo/users'), request('/api/me')]);
    if (results[0].status === 'fulfilled') { state.users = results[0].value.users || []; $('demo-user').replaceChildren(new Option('테스트 계정을 골라주세요', ''), ...state.users.map(user => new Option('테스트 계정 · ' + (roleNames[user.role] || user.role) + ' (' + user.role + ') · ' + user.name, user.id))); describeDemo(); }
    if (results[1].status === 'fulfilled') {
      const restoredUser = results[1].value.user;
      if (!$('demo-user').value && restoredUser && state.users.some(user => user.id === restoredUser.id)) {
        $('demo-user').value = restoredUser.id;
        describeDemo();
      }
      await acceptSession(results[1].value);
    }
    else { renderIdentity(); if (results[0].status === 'rejected' && ![401,403,404].includes(results[0].reason.status)) message('notice', '계정 목록을 가져오지 못했어요. 페이지를 새로고침해 다시 시도해주세요. ' + errorText(results[0].reason), 'error'); const error = results[1].reason; if (error.status !== 401 && error.status !== 403) message('notice', errorText(error), 'error'); }
  }
  start();
})();
