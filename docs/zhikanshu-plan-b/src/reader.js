(function () {
  'use strict';
  const A=window.App, R={generation:0,pages:[],page:0,selection:null,notesTab:'notes',catalogQuery:'',refresh:null,chapterJob:null,observer:null,startedAt:0};
  const e=value=>A.esc(String(value??'')), settings=()=>A.state.settings, active=()=>A.book(A.ui.activeBookId);
  const chapterIndex=b=>Math.max(0,Math.min(Math.max(0,(b?.chapters?.length||0)-1),Number(b?.position?.chapter)||0));
  const chapterText=(b,index)=>Array.isArray(b?.chapters?.[index]?.paras)?b.chapters[index].paras.join('\n\n'):'';
  const normalize=value=>String(value||'').normalize('NFKC').replace(/[\s，。、：:；“”‘’「」『』《》〈〉!?？！.,]/g,'');
  const urlKey=value=>String(value||'').split('#')[0].replace(/\/$/,'');
  const uid=prefix=>prefix+'_'+Date.now().toString(36)+'_'+Math.random().toString(36).slice(2,7);
  const btn=(action,label,attributes='',className='secondary')=>'<button class="'+className+'" data-action="'+action+'" '+attributes+'>'+label+'</button>';
  const sourceName=b=>b?.type==='local'?'本地书籍':A.source(b?.sourceId)?.name||'未选择书源';
  function directory(b){const variant=b?.variants?.find(v=>v.sourceId===b.sourceId),list=b?.toc?.length?b.toc:variant?.toc?.length?variant.toc:b?.chapters||[];return list.filter(c=>!/^(版权信息|版权页|附录)(\s|$)/.test(String(c.title||'').trim()));}
  function loadedChapter(b,entry,index){
    if(!entry)return-1;const link=urlKey(entry.sourceUrl||entry.url),title=normalize(entry.title);
    let found=link?b.chapters.findIndex(c=>urlKey(c.sourceUrl||c.url)===link):-1;
    if(found<0&&title)found=b.chapters.findIndex(c=>normalize(c.title)===title);
    if(found<0&&!b.toc?.length&&!b.variants?.find(v=>v.sourceId===b.sourceId)?.toc?.length&&b.chapters[index])found=index;
    return found;
  }
  A.readingProgress=function(b){
    const chapters=b?.chapters||[],ch=chapterIndex(b),lengths=chapters.map((_,i)=>chapterText(b,i).length),length=lengths[ch]||0,offset=Math.min(length,Math.max(0,Number(b?.position?.offset)||0));
    const entries=directory(b),totalChapters=b?.type==='network'?Math.max(entries.length,Number(b.tocCount)||0,chapters.length):chapters.length;
    const estimated=b?.type==='network'&&totalChapters>chapters.length,current=chapters[ch];
    let tocIndex=ch;
    if(estimated&&current){const link=urlKey(current.sourceUrl||current.url);let match=link?entries.findIndex(c=>urlKey(c.sourceUrl||c.url)===link):-1;if(match<0)match=entries.findIndex(c=>normalize(c.title)===normalize(current.title));tocIndex=match>=0?match:Number.isInteger(current.tocIndex)?current.tocIndex:ch;}
    tocIndex=Math.max(0,Math.min(Math.max(0,totalChapters-1),tocIndex));
    const fraction=length?offset/length:0,totalLength=lengths.reduce((a,n)=>a+n,0),atChapterEnd=!!length&&offset>=length;
    const atEnd=estimated?atChapterEnd&&tocIndex===totalChapters-1:!!totalLength&&ch===chapters.length-1&&atChapterEnd,completed=b?.completedManually===true||atEnd;
    const raw=estimated?(tocIndex+fraction)/Math.max(1,totalChapters)*100:totalLength?(lengths.slice(0,ch).reduce((a,n)=>a+n,0)+offset)/totalLength*100:0;
    return{percent:completed?100:Number(Math.min(99,Math.max(0,raw)).toFixed(3)),completed,estimated,chapter:ch,tocIndex,totalChapters,fraction,atChapterEnd,atEnd};
  };
  A.syncReadingProgress=function(b){const p=A.readingProgress(b);if(b){b.progress=p.percent;b.completed=p.completed;}return p;};
  function persistPosition(ch,offset){const b=active();if(!b)return;b.position={chapter:ch,offset:Math.max(0,Math.min(chapterText(b,ch).length,Number(offset)||0))};b.lastReadAt=Date.now();A.state.lastBookId=b.id;A.syncReadingProgress(b);A.persist();}
  function clearSelection(){R.selection=null;window.getSelection()?.removeAllRanges();const bar=document.getElementById('reader-selection');if(bar)bar.hidden=true;}
  function cancelRefresh(){if(R.refresh){clearTimeout(R.refresh.timer);R.refresh=null;updateRefresh();}}
  function cancelChapterJob(){if(R.chapterJob){clearTimeout(R.chapterJob.timer);R.chapterJob=null;}}
  function cancelWork(){cancelRefresh();cancelChapterJob();clearTimeout(R.scrollTimer);clearTimeout(R.resizeTimer);clearTimeout(R.tipTimer);R.generation++;R.observer?.disconnect();R.observer=null;}
  function context(){const b=active(),el=document.getElementById('reader-copy');return b?{route:A.ui.route,book:b,id:b.id,chapter:chapterIndex(b),chapterData:b.chapters?.[chapterIndex(b)],sourceId:b.sourceId||null,offset:Number(b.position?.offset)||0,generation:R.generation,page:R.page,mode:settings().readingMode,scrollTop:el?.scrollTop||0}:null;}
  function currentContext(c){const b=active(),el=document.getElementById('reader-copy');return !!(c&&A.ui.route===c.route&&b===c.book&&b.id===c.id&&chapterIndex(b)===c.chapter&&b.chapters?.[c.chapter]===c.chapterData&&(b.sourceId||null)===c.sourceId&&(Number(b.position?.offset)||0)===c.offset&&R.generation===c.generation&&R.page===c.page&&settings().readingMode===c.mode&&(c.mode!=='scroll'||(el?.scrollTop||0)===c.scrollTop));}
  function themeClass(){return 'reader-sheet-theme reader-sheet-'+(settings().readerTheme||'paper');}
  function readerSheet(id,title,render,options={}){A.sheet(id,title,render,{...options,className:themeClass()+' '+(options.className||'')});}
  function setTools(show){
    A.ui.readerTools=!!show;A.ui.readerHintSeen=true;
    const root=document.getElementById('reader-page'),copy=document.getElementById('reader-copy');if(!root)return;
    const panels=[...root.querySelectorAll('.reader-top-tools,.reader-bottom-tools')];
    if(!show&&panels.some(p=>p.contains(document.activeElement)))copy?.focus({preventScroll:true});
    root.classList.toggle('reader-immersive',!show);panels.forEach(p=>{p.inert=!show;p.setAttribute('aria-hidden',String(!show));});
    const hint=document.getElementById('reader-hint');if(hint)hint.hidden=true;
  }
  A.openReader=function(id){
    const b=A.book(id);if(!b){A.toast('没有找到这本书');return;}cancelWork();clearSelection();
    A.ui.activeBookId=id;A.ui.readerTools=false;R.bookId=id;R.pages=[];R.page=0;R.startedAt=Date.now();b.position=b.position||{chapter:0,offset:0};b.lastReadAt=Date.now();A.state.lastBookId=id;A.syncReadingProgress(b);A.persist();
    if(A.ui.route==='reader'){A.closeSheet();A.render();}else A.navigate('reader',{bookId:id,back:A.ui.route});
  };
  A.readerRepaint=function(){cancelWork();clearSelection();if(A.ui.route==='reader')A.render();};
  A.onLeave.reader=function(){cancelWork();clearSelection();const b=active();if(b)A.syncReadingProgress(b);if(R.startedAt){A.state.stats.seconds=(A.state.stats.seconds||0)+Math.max(0,Math.floor((Date.now()-R.startedAt)/1000));R.startedAt=0;}A.persist();};
  A.views.reader=function(){
    const b=active();if(!b)return '<div class="page">'+A.empty('book','没有找到这本书','回到书架，重新选择一本书。',btn('nav:shelf','回到书架'))+'</div>';
    if(!b.chapters?.length)return '<div class="page"><header class="page-header">'+btn('nav:back',A.icon('back'),'aria-label="返回"','icon-button')+'<h1 class="page-title">'+e(b.title)+'</h1></header>'+A.empty('book','还没有可读正文','目录可以查看；载入正文后，再从这里开始阅读。',btn('reader:catalog','查看目录')+btn('reader:source','选择书源','','text-button'))+'</div>';
    const s=settings(),ch=chapterIndex(b),p=A.readingProgress(b),shown=!!A.ui.readerTools,theme=s.readerTheme||'paper';
    return `<div class="reader-page reader-theme-${e(theme)} reader-font-${s.font==='sans'?'sans':'serif'} ${shown?'':'reader-immersive'} ${s.readingMode==='scroll'?'reader-scroll':''}" id="reader-page" style="--reader-size:${Number(s.fontSize)||22}px;--reader-leading:${Number(s.lineHeight)||1.95};--reader-margin:${Number(s.margin)||26}px;--reader-gap:${Number(s.paragraphGap)||22}px">
      <div class="reader-running-top"><span title="${e(b.title+' · '+sourceName(b))}">${e(b.title)} <i>·</i> ${e(sourceName(b))}</span><span id="reader-running-page">排版中</span></div>
      <div class="reader-viewport" id="reader-stage"><article class="reader-copy" id="reader-copy" tabindex="0" aria-label="${e(b.chapters[ch].title)}。轻点中间显示工具，左右轻点翻页。"></article></div>
      <div class="reader-running-bottom"><span title="${e(b.chapters[ch].title)}">${e(b.chapters[ch].title)}</span><span id="reader-percent" title="阅读进度${p.estimated?'，按完整目录与章内位置估算':''}">${Math.round(p.percent)}%</span></div>
      <header class="reader-top-tools" ${shown?'':'inert'} aria-hidden="${!shown}">${btn('nav:back',A.icon('back'),'aria-label="退出阅读"','icon-button')}<div class="reader-tool-title"><strong>${e(b.title)}</strong><small>${e(b.contentLabel||b.format||'阅读')}</small></div>${btn('reader:refresh',A.icon('refresh',18)+'<span>刷新</span>','id="reader-refresh" aria-label="刷新当前章节" aria-busy="false" title="重新载入已保存的章节"','reader-refresh')}${btn('reader:more',A.icon('more'),'aria-label="阅读更多选项"','icon-button')}</header>
      <footer class="reader-bottom-tools" ${shown?'':'inert'} aria-hidden="${!shown}"><div class="reader-page-controls">${btn('reader:prev',A.icon('chevronLeft',18)+'<span>上一页</span>','id="reader-prev"','reader-page-step')}${btn('reader:catalog','第 '+(p.tocIndex+1)+' 章','id="reader-location"','reader-location')}${btn('reader:next','<span>下一页</span>'+A.icon('chevronRight',18),'id="reader-next"','reader-page-step')}</div><div class="reader-tools">${btn('reader:catalog',A.icon('list',24)+'<span>目录</span>','','reader-tool')}${btn('reader:source',A.icon('source',24)+'<span>换源</span>',b.type==='local'?'aria-disabled="true" title="本地书籍无需换源"':'','reader-tool '+(b.type==='local'?'is-unavailable':''))}${btn('reader:notes',A.icon('notes',24)+'<span>笔记</span>','','reader-tool')}${btn('reader:type',A.icon('type',24)+'<span>排版</span>','','reader-tool')}</div></footer>
      <div class="reader-selection" id="reader-selection" hidden>${btn('reader:copy',A.icon('copy',17)+'复制','','text-button')}${btn('reader:write',A.icon('edit',17)+'写摘记','','text-button')}</div>
      ${!A.ui.readerHintSeen?'<div class="reader-hint" id="reader-hint"><span>轻点中间，呼出阅读工具</span>'+btn('reader:dismiss-hint','知道了','','text-button')+'</div>':''}
      <span class="reader-live" id="reader-live" role="status" aria-live="polite"></span>
    </div>`;
  };
  function textHTML(text,start,full){let offset=start;return text.split(/(\n\n+)/).map(part=>{const at=offset;offset+=part.length;if(!part||/^\n+$/.test(part))return'';return '<p data-offset="'+at+'"'+(at>0&&full[at-1]!=='\n'?' class="reader-continued"':'')+'>'+e(part).replace(/\n/g,'<br>')+'</p>';}).join('');}
  function pageBreak(text,start,end){
    if(end>=text.length)return end;
    const noStart='，。！？；：、）》〉」』】〕〗〙〛’”％‰℃°…—,.!?;:)]}>',noEnd='（(《〈「『【〔〖〘〚‘“[{<';
    let cut=end;
    while(cut>start){
      let next=cut;while(next<text.length&&/\s/.test(text[next]))next++;
      let previous=cut-1;if(previous>start&&/[\uDC00-\uDFFF]/.test(text[previous])&&/[\uD800-\uDBFF]/.test(text[previous-1]))previous--;
      let last=cut-1;while(last>=start&&/\s/.test(text[last]))last--;
      if(!noStart.includes(text[next]||'\0')&&!noEnd.includes(text[last]||'\0'))break;
      cut=previous;
    }
    return cut>start?cut:end;
  }
  function paginate(){
    const b=active(),el=document.getElementById('reader-copy');if(A.ui.route!=='reader'||!b||!el)return;
    const ch=chapterIndex(b),full=chapterText(b,ch),offset=Number(b.position?.offset)||0;
    if(settings().readingMode==='scroll'){
      el.innerHTML=textHTML(full,0,full);R.pages=[{start:0,end:full.length}];R.page=0;R.restoring=true;
      const nodes=[...el.querySelectorAll('p[data-offset]')];let anchor=nodes[0];for(const n of nodes)if(Number(n.dataset.offset)<=offset)anchor=n;
      if(anchor)el.scrollTop=anchor.offsetTop-(nodes[0]?.offsetTop||0)+anchor.offsetHeight*Math.max(0,Math.min(1,(offset-Number(anchor.dataset.offset))/Math.max(1,anchor.textContent.length)));
      const generation=R.generation;requestAnimationFrame(()=>{if(generation===R.generation)R.restoring=false;});
      el.onscroll=()=>{if(R.restoring)return;cancelRefresh();const top=el.getBoundingClientRect().top,n=nodes.find(n=>n.getBoundingClientRect().bottom>top+5)||nodes[nodes.length-1];if(!n)return;const box=n.getBoundingClientRect(),at=Number(n.dataset.offset)+Math.floor(n.textContent.length*Math.max(0,Math.min(1,(top-box.top)/Math.max(1,box.height))));b.position.offset=Math.min(full.length,at);clearTimeout(R.scrollTimer);const sourceId=b.sourceId;R.scrollTimer=setTimeout(()=>{if(A.ui.route==='reader'&&active()===b&&chapterIndex(b)===ch&&R.generation===generation&&b.sourceId===sourceId){A.syncReadingProgress(b);A.persist();updateLabels();}},160);};
    }else{
      el.onscroll=null;el.scrollTop=0;const measure=document.createElement('div');measure.className='reader-measure';measure.style.width=el.clientWidth+'px';el.appendChild(measure);const available=Math.max(80,el.clientHeight-3),pages=[];let start=0;
      try{while(start<full.length){let lo=1,hi=Math.min(5000,full.length-start),best=1;while(lo<=hi){const mid=Math.floor((lo+hi)/2);measure.innerHTML=textHTML(full.slice(start,start+mid),start,full);if(measure.scrollHeight<=available){best=mid;lo=mid+1;}else hi=mid-1;}let end=start+best;if(end<full.length){const part=full.slice(start,end),boundary=Math.max(part.lastIndexOf('\n\n'),part.lastIndexOf('。')+1,part.lastIndexOf('！')+1,part.lastIndexOf('？')+1);if(boundary>best*.7)end=start+boundary;if(/[\uDC00-\uDFFF]/.test(full[end])&&/[\uD800-\uDBFF]/.test(full[end-1]))end+=end-start===1?1:-1;end=pageBreak(full,start,end);}pages.push({start,end});start=end;}}finally{measure.remove();}
      R.pages=pages.length?pages:[{start:0,end:0}];R.page=Math.max(0,R.pages.findIndex(p=>offset>=p.start&&offset<p.end));if(offset>=full.length)R.page=R.pages.length-1;displayPage(false);
    }
    updateLabels();
  }
  function displayPage(save){const b=active(),el=document.getElementById('reader-copy'),p=R.pages[R.page];if(!b||!el||!p)return;const ch=chapterIndex(b),full=chapterText(b,ch);el.innerHTML=textHTML(full.slice(p.start,p.end),p.start,full);if(save)persistPosition(ch,p.start);updateLabels();}
  function updateLabels(){
    const b=active();if(!b)return;const p=A.readingProgress(b),scroll=settings().readingMode==='scroll',byId=id=>document.getElementById(id),prev=byId('reader-prev'),next=byId('reader-next');
    if(byId('reader-running-page'))byId('reader-running-page').textContent=scroll?'滚动阅读':'本章 '+(R.page+1)+' / '+Math.max(1,R.pages.length);
    if(byId('reader-percent')){byId('reader-percent').textContent=Math.round(p.percent)+'%';byId('reader-percent').setAttribute('aria-label','阅读进度 '+Math.round(p.percent)+'%');}
    if(byId('reader-location'))byId('reader-location').textContent='第 '+(p.tocIndex+1)+' / '+p.totalChapters+' 章';
    if(prev){prev.disabled=p.tocIndex===0&&(scroll||R.page===0);prev.innerHTML=A.icon('chevronLeft',18)+'<span>'+(scroll||R.page===0?'上一章':'上一页')+'</span>';}
    if(next)next.innerHTML='<span>'+((scroll||R.page===R.pages.length-1)?(p.tocIndex===p.totalChapters-1?'读完了':'下一章'):'下一页')+'</span>'+A.icon('chevronRight',18);
  }
  A.afterRender.reader=function(){
    const wasLoadingChapter=!!R.chapterJob&&A.ui.sheet?.id==='reader-chapter-load';cancelWork();if(wasLoadingChapter)A.closeSheet();const generation=R.generation,b=active();if(!b)return;const phone=document.getElementById('phone');if(phone)phone.dataset.readerTheme=settings().readerTheme||'paper';R.bookId=b.id;const stage=document.getElementById('reader-stage'),copy=document.getElementById('reader-copy');if(!stage||!copy)return;
    requestAnimationFrame(()=>{if(generation===R.generation)paginate();});let down=null;
    stage.addEventListener('pointerdown',ev=>{down={x:ev.clientX,y:ev.clientY,time:Date.now()};});
    stage.addEventListener('pointerup',ev=>{
      const selected=window.getSelection();
      if(selected?.toString().trim()&&stage.contains(selected.anchorNode)){
        const range=selected.getRangeAt(0),node=range.startContainer.nodeType===1?range.startContainer:range.startContainer.parentElement,para=node?.closest?.('p[data-offset]');let offset=para?Number(para.dataset.offset):Number(b.position.offset)||0;
        if(para)try{const prefix=document.createRange();prefix.selectNodeContents(para);prefix.setEnd(range.startContainer,range.startOffset);offset+=prefix.toString().length;}catch(_){}
        R.selection={bookId:b.id,sourceId:b.sourceId||null,chapter:chapterIndex(b),offset,text:selected.toString()};document.getElementById('reader-selection').hidden=false;return;
      }
      R.selection=null;document.getElementById('reader-selection').hidden=true;if(!down)return;
      const dx=ev.clientX-down.x,dy=ev.clientY-down.y,elapsed=Date.now()-down.time;
      if(settings().readingMode==='page'&&Math.abs(dx)>45&&Math.abs(dx)>Math.abs(dy)*1.4&&elapsed<850){step(dx<0?1:-1);return;}
      if(Math.abs(dx)>12||Math.abs(dy)>12||elapsed>500)return;const box=stage.getBoundingClientRect(),x=(ev.clientX-box.left)/box.width;
      if(settings().readingMode==='page'&&x<.22)step(-1);else if(settings().readingMode==='page'&&x>.78)step(1);else setTools(!A.ui.readerTools);
    });
    if(window.ResizeObserver){let previous='';R.observer=new ResizeObserver(entries=>{const box=entries[0].contentRect,key=Math.round(box.width)+':'+Math.round(box.height);if(key!==previous){previous=key;clearTimeout(R.resizeTimer);R.resizeTimer=setTimeout(()=>{if(A.ui.route==='reader'&&generation===R.generation){cancelRefresh();paginate();}},80);}});R.observer.observe(copy);}
    if(!A.ui.readerHintSeen)R.tipTimer=setTimeout(()=>{if(generation===R.generation){const hint=document.getElementById('reader-hint');if(hint)hint.hidden=true;}},4500);
  };
  A.readerKeydown=function(ev){
    if(A.ui.route!=='reader'||A.ui.sheet||ev.defaultPrevented||ev.isComposing||ev.altKey||ev.ctrlKey||ev.metaKey||ev.shiftKey||ev.target?.isContentEditable||['INPUT','TEXTAREA','SELECT'].includes(ev.target?.tagName))return;
    if((ev.key==='Enter'||ev.key===' ')&&ev.target?.id==='reader-copy'){ev.preventDefault();setTools(!A.ui.readerTools);return;}
    if(ev.key==='ArrowRight'||ev.key==='ArrowLeft'){if(window.getSelection()?.toString())return;ev.preventDefault();step(ev.key==='ArrowRight'?1:-1);}
    else if(ev.key==='Escape'){ev.preventDefault();setTools(!A.ui.readerTools);}
  };
  function jump(ch,offset=0){cancelWork();clearSelection();persistPosition(ch,offset);A.ui.readerTools=false;A.closeSheet();if(A.ui.route==='reader')A.render();else A.openReader(active().id);}
  function step(direction){
    const b=active();if(!b?.chapters?.length)return;cancelRefresh();clearTimeout(R.scrollTimer);clearSelection();const scroll=settings().readingMode==='scroll',p=A.readingProgress(b);
    if(!scroll&&direction>0&&R.page<R.pages.length-1){R.page++;displayPage(true);if(settings().autoHide)setTools(false);return;}
    if(!scroll&&direction<0&&R.page>0){R.page--;displayPage(true);if(settings().autoHide)setTools(false);return;}
    const target=p.tocIndex+direction;if(target<0){A.toast('已经是第一章');return;}
    if(target>=p.totalChapters){persistPosition(chapterIndex(b),chapterText(b,chapterIndex(b)).length);readerSheet('reader-finish','读到这里，真好',()=>'<div class="reader-finish">'+A.icon('checkCircle',42)+'<h3>已读完《'+e(b.title)+'》</h3><p>书签和摘记仍留在这里，随时可以回来。</p>'+btn('reader:notes','回看笔记')+btn('reader:restart','从头再读','','text-button')+btn('nav:shelf','回到书架','','text-button')+'</div>');return;}
    const entries=directory(b),found=loadedChapter(b,entries[target],target);if(found>=0){jump(found,direction<0&&!scroll?Math.max(0,chapterText(b,found).length-1):0);return;}loadChapter(target);
  }
  function catalogList(){const b=active(),entries=directory(b),p=A.readingProgress(b),query=R.catalogQuery.trim();const rows=entries.map((entry,index)=>({entry,index})).filter(x=>!query||x.entry.title?.includes(query));return rows.length?rows.map(({entry,index})=>'<button class="reader-chapter-row '+(p.tocIndex===index?'is-current':'')+'" data-action="reader:chapter" data-index="'+index+'" '+(p.tocIndex===index?'aria-current="location"':'')+'><span class="reader-chapter-number">'+String(index+1).padStart(2,'0')+'</span><span class="reader-chapter-copy">'+e(entry.title||'第 '+(index+1)+' 章')+'<small>'+(loadedChapter(b,entry,index)>=0?'已保存正文':'尚未保存正文')+'</small></span>'+(p.tocIndex===index?A.icon('check',17):A.icon('chevronRight',17))+'</button>').join(''):A.empty('search','没有找到这一章','换一个短一点的关键词试试。');}
  function showCatalog(){const b=active();if(!b)return;R.catalogQuery='';readerSheet('reader-catalog','目录',()=>{const count=directory(b).length,total=Math.max(count,Number(b.tocCount)||0);return '<div class="reader-catalog-intro"><strong>'+e(b.title)+'</strong><span>'+total+' 项目录 · 已保存 '+b.chapters.length+' 章正文</span></div>'+(count<total?'<p class="notice small">当前保存了前 '+count+' 项目录，其余章节需要取得完整目录后查看。</p>':'')+'<input class="field reader-catalog-query" type="search" data-input="reader:catalog-query" aria-label="搜索章节" placeholder="搜索章节"><div id="reader-catalog-list">'+catalogList()+'</div>';});}
  function sourceProblem(b){if(b.type==='local')return'';const source=A.source(b.sourceId);if(!source||b.needsSource)return'当前书源已移除，请先选择其他书源。';if(!source.enabled)return'当前书源已停用。可以重新启用，或换一个书源。';if(source.status==='error')return'这个书源暂不可用，可以换源后再试。';return'';}
  function chapterJobBody(){const job=R.chapterJob;if(!job)return'';const entry=directory(active())[job.index];if(job.status==='loading')return'<div class="reader-load-state"><span class="reader-spinner" aria-hidden="true"></span><h3>正在载入这一章</h3><p>'+e(entry?.title||'章节内容')+'</p><p class="small muted">当前阅读位置会为你保留。</p></div>';return '<div class="reader-load-state">'+A.icon('file',38)+'<h3>这一章暂时还不能阅读</h3><p>'+e(job.error)+'</p><p class="small muted">原有正文与阅读位置已保留。</p><div class="reader-recovery">'+btn('reader:retry-chapter','重试','','primary')+btn('reader:source','换源')+btn('reader:catalog','返回目录','','text-button')+'</div></div>';}
  function loadChapter(index){
    const b=active();if(!b)return;const entries=directory(b),entry=entries[index];if(!entry)return;const found=loadedChapter(b,entry,index);if(found>=0){jump(found,0);return;}
    A.closeSheet();cancelChapterJob();const job={...context(),index,status:'loading'};R.chapterJob=job;
    readerSheet('reader-chapter-load','章节内容',chapterJobBody,{onClose:()=>{if(R.chapterJob===job)cancelChapterJob();}});
    job.timer=setTimeout(()=>{
      if(R.chapterJob!==job||!currentContext(job)||A.ui.sheet?.id!=='reader-chapter-load')return;
      const current=active(),problem=sourceProblem(current),archived=(current.variants||[]).find(v=>v.sourceId===current.sourceId)?.chapters?.find(ch=>normalize(ch.title)===normalize(entry.title));
      if(!problem&&A.ui.scenario!=='offline'&&archived?.paras?.join('').trim()){
        const target=current.chapters.length,copy=JSON.parse(JSON.stringify(archived));
        if(A.commit(s=>{const book=s.books.find(x=>x.id===job.id);book.chapters.push(copy);book.position={chapter:target,offset:0};A.syncReadingProgress(book);},{message:'已载入保存的章节'})){A.closeSheet();if(A.ui.route==='reader')A.readerRepaint({preservePosition:true});else A.openReader(job.id);}else{job.status='error';job.error='已找到保存的正文，但这次未能保存更改。原阅读位置保持不变，请重试。';A.refreshSheet();}return;
      }
      job.status='error';job.error=problem||(A.ui.scenario==='offline'?'当前离线，这一章尚未保存。已有章节仍可继续阅读。':'已取得章节目录，但还没有保存这一章的正文。可以重试、换源，或先阅读已有章节。');A.refreshSheet();
    },500);
  }
  function updateRefresh(){const button=document.getElementById('reader-refresh'),status=document.getElementById('reader-live'),busy=!!R.refresh;if(button){button.setAttribute('aria-busy',String(busy));button.setAttribute('aria-disabled',String(busy));button.innerHTML=A.icon('refresh',18)+'<span>'+(busy?'载入中':'刷新')+'</span>';}if(status)status.textContent=busy?'正在重新载入当前章节':'';}
  function refreshFailure(c,reason){if(!currentContext(c)||A.ui.sheet)return;R.refreshFailure=c;readerSheet('reader-refresh-error','本章未能重新载入',()=>'<div class="reader-load-state">'+A.icon('alert',34)+'<p>'+e(reason)+'</p><p class="small muted">当前正文、书签和阅读位置已保留。</p><div class="reader-recovery">'+btn('reader:retry-refresh','重试','','primary')+(c.book.type==='network'?btn('reader:source','换源'):btn('reader:close','返回阅读'))+'</div></div>',{onClose:()=>{if(R.refreshFailure===c)R.refreshFailure=null;}});}
  function refreshChapter(){
    if(R.refresh||A.ui.route!=='reader'||A.ui.sheet)return;const c=context(),b=active(),el=document.getElementById('reader-copy');if(!c||!el)return;
    const problem=sourceProblem(b);if(problem){refreshFailure(c,problem);return;}R.refresh=c;updateRefresh();
    // Delayed local adapter only: re-read stored public-domain text. Never a new network fetch.
    c.timer=setTimeout(()=>{if(R.refresh!==c)return;if(!currentContext(c)||A.ui.sheet){cancelRefresh();return;}const error=sourceProblem(active())||(A.ui.scenario==='refresh-error'?'这次没有完成重新载入，请重试。':A.ui.scenario==='offline'&&b.type==='network'?'当前离线，暂时无法检查书源。':'');cancelRefresh();if(error){refreshFailure(c,error);return;}
      const old={nodes:[...el.childNodes],scrollTop:el.scrollTop,onScroll:el.onscroll,pages:R.pages,page:R.page};
      try{clearSelection();paginate();if(c.mode==='scroll')el.scrollTop=old.scrollTop;A.toast('已重新载入本章');}catch(_){el.replaceChildren(...old.nodes);el.scrollTop=old.scrollTop;el.onscroll=old.onScroll;R.pages=old.pages;R.page=old.page;R.restoring=false;refreshFailure(c,'正文排版暂时未能完成，请重试。');}
    },500);
  }
  function selectedBookmark(){const b=active();if(!b)return;const ch=chapterIndex(b),offset=Number(b.position?.offset)||0,page=A.ui.route==='reader'&&R.bookId===b.id?R.pages[R.page]:null;return A.state.bookmarks.find(m=>m.bookId===b.id&&m.chapter===ch&&(settings().readingMode==='scroll'?Math.abs(m.offset-offset)<28:page?m.offset>=page.start&&m.offset<Math.max(page.end,page.start+1):m.offset===offset));}
  function refreshRecords(){if(A.ui.sheet?.id==='reader-notes')A.refreshSheet();else if(A.ui.route==='notes')A.render();updateLabels();}
  function removeRecord(kind,id){const list=A.state[kind],index=list.findIndex(x=>x.id===id),item=list[index];if(!item)return;const saved={...item},name=kind==='notes'?'摘记':'书签';
    const undo=()=>{if(A.commit(s=>{if(!s[kind].some(x=>x.id===id))s[kind].splice(Math.min(index,s[kind].length),0,saved);},{message:'已恢复'+name}))refreshRecords();};
    if(A.commit(s=>{s[kind]=s[kind].filter(x=>x.id!==id);},{message:'已删除'+name,undo}))refreshRecords();
  }
  function toggleBookmark(){const b=active();if(!b)return;if(!chapterText(b,chapterIndex(b))){A.toast('正文载入后，就可以记住阅读位置。');return;}const current=selectedBookmark();if(current){removeRecord('bookmarks',current.id);return;}const ch=chapterIndex(b),offset=Math.max(0,Math.min(chapterText(b,ch).length,Number(b.position?.offset)||0)),item={id:uid('mark'),bookId:b.id,chapter:ch,offset,text:chapterText(b,ch).slice(offset,offset+80),createdAt:Date.now()};if(A.commit(s=>s.bookmarks.unshift(item),{message:'已记住这一页'}))refreshRecords();}
  function recordTabs(id){const notes=A.state.notes.filter(n=>!id||n.bookId===id),marks=A.state.bookmarks.filter(n=>!id||n.bookId===id);return '<div class="segment notes-tabs" role="tablist" aria-label="记录类型">'+[['notes','摘记',notes.length],['bookmarks','书签',marks.length]].map(([key,label,count])=>btn('reader:record-tab',label+' <span>'+count+'</span>','data-tab="'+key+'" role="tab" aria-selected="'+(R.notesTab===key)+'"',R.notesTab===key?'active':'')).join('')+'</div>';}
  function recordList(id){const list=A.state[R.notesTab].filter(n=>!id||n.bookId===id);if(!list.length)return A.empty(R.notesTab==='notes'?'notes':'bookmark',R.notesTab==='notes'?'把有感触的字句留下':'记住喜欢的那一页',R.notesTab==='notes'?'选择正文，或轻点「写摘记」，留下此刻的想法。':'在阅读时添加书签，下次直接回到这里。');return list.map(item=>{const b=A.book(item.bookId),note=R.notesTab==='notes';return '<article class="notes-record"><header><span>'+e(b?.title||'已移除的书籍')+'</span><div>'+(note?btn('reader:edit-note',A.icon('edit',18),'data-id="'+e(item.id)+'" aria-label="编辑摘记"','icon-button'):'')+btn('reader:delete-record',A.icon('trash',18),'data-id="'+e(item.id)+'" data-kind="'+R.notesTab+'" aria-label="删除'+(note?'摘记':'书签')+'"','icon-button')+'</div></header><button class="notes-record-open" data-action="reader:record-open" data-id="'+e(item.id)+'" data-kind="'+R.notesTab+'"><blockquote>'+e(note?item.quote:item.text)+'</blockquote>'+(note&&item.text?'<p>'+e(item.text)+'</p>':'')+'<footer><span>'+e(b?.chapters?.[item.chapter]?.title||'原文位置')+'</span><span>回到原文 '+A.icon('chevronRight',15)+'</span></footer></button></article>';}).join('');}
  function showNotes(){const b=active();if(!b)return;readerSheet('reader-notes','本书笔记',()=>'<div class="notes-hub-heading"><p>'+e(b.title)+'</p>'+btn('reader:export',A.icon('download',18),'data-id="'+e(b.id)+'" aria-label="导出本书笔记与书签"','icon-button')+'</div><div class="notes-quick">'+btn('reader:bookmark',A.icon('bookmark',20)+(selectedBookmark()?'取消书签':'加书签'),'aria-pressed="'+!!selectedBookmark()+'"',selectedBookmark()?'secondary is-saved':'secondary')+btn('reader:write',A.icon('edit',20)+'写摘记','','primary')+'</div>'+recordTabs(b.id)+recordList(b.id));}
  A.views.notes=()=>'<div class="page notes-page"><header class="page-header">'+btn('nav:back',A.icon('back'),'aria-label="返回"','icon-button')+'<h1 class="page-title">'+(A.ui.notesBookId?'本书笔记':'我的笔记')+'</h1>'+btn('reader:export',A.icon('download'),'data-id="'+e(A.ui.notesBookId||'')+'" aria-label="导出笔记与书签"','icon-button')+'</header><main class="body-scroll">'+recordTabs(A.ui.notesBookId)+recordList(A.ui.notesBookId)+'</main></div>';
  const drafts=()=>A.ui.readerDrafts||(A.ui.readerDrafts={});
  function captureDraft(form){if(!form||form.saved||form.discarded||!form.dirty)return;const draft={text:form.text,quote:form.quote,bookId:form.bookId,chapter:form.chapter,offset:form.offset,updatedAt:Date.now()};drafts()[form.key]=draft;A.commit(s=>{s.drafts=s.drafts||{};s.drafts[form.key]=draft;});}
  function noteFormHTML(){const f=R.form,b=A.book(f.bookId);return '<div class="notes-context"><span>'+e(b?.title||'阅读摘记')+' · '+e(b?.chapters?.[f.chapter]?.title||'原文位置')+'</span><blockquote>'+e(f.quote)+'</blockquote></div><label class="form-label" for="reader-thought">我的想法 <small class="muted">可留空，仅保存摘录</small></label><textarea class="field notes-thought" id="reader-thought" data-input="reader:thought" maxlength="3000" rows="5" placeholder="此刻想到的，留给下一次阅读……">'+e(f.text)+'</textarea><div class="notes-draft-status"><span id="reader-draft-label" role="status">'+(f.dirty?'草稿已保留':'关闭后可以回来继续写')+'</span>'+btn('reader:discard-draft','放弃草稿','','text-button')+'</div><div class="reader-recovery">'+btn('reader:close','稍后再写')+btn('reader:save-note',f.mode==='edit'?'保存修改':'保存摘记','','primary')+'</div>';}
  function writeNote(id){
    let form;
    if(id){const item=A.state.notes.find(n=>n.id===id);if(!item)return;form={mode:'edit',id,bookId:item.bookId,chapter:item.chapter,offset:item.offset,quote:item.quote,text:item.text||'',key:JSON.stringify(['edit',id,item.updatedAt||0,item.text||''])};}
    else{const b=active();if(!b)return;const ch=chapterIndex(b),selection=R.selection&&R.selection.bookId===b.id&&R.selection.chapter===ch&&R.selection.sourceId===(b.sourceId||null)?R.selection:null,offset=selection?selection.offset:Math.max(0,Math.min(chapterText(b,ch).length,Number(b.position?.offset)||0));form={mode:'new',bookId:b.id,chapter:ch,offset,quote:selection?selection.text:chapterText(b,ch).slice(offset,offset+160).trim(),text:'',key:JSON.stringify(['new',b.id,b.sourceId||null,ch,offset])};}
    const saved=drafts()[form.key]||A.state.drafts?.[form.key];if(saved){form.text=saved.text;form.quote=form.mode==='new'?saved.quote:form.quote;form.dirty=true;}form.fromHub=A.ui.sheet?.id==='reader-notes';R.form=form;
    readerSheet('reader-note-editor',form.mode==='edit'?'编辑我的想法':'写摘记',noteFormHTML,{onClose:()=>captureDraft(form)});
  }
  function saveNote(){const f=R.form;if(!f)return;const text=String(f.text||'').trim();if(!text&&!f.quote){A.toast('写一点想法再保存吧');return;}const old=f.mode==='edit'?A.state.notes.find(n=>n.id===f.id):null;if(f.mode==='edit'&&!old){A.toast('这条摘记已被移除');return;}const before=old?{text:old.text,updatedAt:old.updatedAt}:null,id=old?.id||uid('note');
    const undo=old?()=>{if(A.commit(s=>{const item=s.notes.find(n=>n.id===id);if(item){item.text=before.text;if(before.updatedAt===undefined)delete item.updatedAt;else item.updatedAt=before.updatedAt;}},{message:'已恢复修改前的想法'}))refreshRecords();}:undefined;
    if(!A.commit(s=>{if(old){const item=s.notes.find(n=>n.id===id);item.text=text;item.updatedAt=Date.now();}else s.notes.unshift({id,bookId:f.bookId,chapter:f.chapter,offset:f.offset,quote:f.quote,text,createdAt:Date.now()});if(s.drafts)delete s.drafts[f.key];},{message:old?'摘记已更新':'摘记已保存',undo})){drafts()[f.key]={...f};const label=document.getElementById('reader-draft-label');if(label)label.textContent='保存未成功，输入仍保留';return;}
    f.saved=true;delete drafts()[f.key];A.closeSheet();clearSelection();if(f.fromHub)showNotes();else if(A.ui.route==='notes')A.render();
  }
  function exportRecords(id){const notes=A.state.notes.filter(n=>!id||n.bookId===id),marks=A.state.bookmarks.filter(n=>!id||n.bookId===id);if(!notes.length&&!marks.length){A.toast('还没有可以导出的记录');return;}const one=(n,note)=>'## '+(A.book(n.bookId)?.title||'阅读记录')+'\n\n> '+String(note?n.quote:n.text).replace(/\n/g,'\n> ')+'\n\n'+(note&&n.text?n.text+'\n\n':'')+(A.book(n.bookId)?.chapters?.[n.chapter]?.title||'')+'\n';const text='# 只看书 · 笔记与书签\n\n# 摘记\n\n'+notes.map(n=>one(n,true)).join('\n---\n\n')+'\n# 书签\n\n'+marks.map(n=>one(n,false)).join('\n---\n\n');if(A.download('只看书_笔记与书签.md',text,'text/markdown'))A.toast('笔记与书签已导出');}
  function settingChoices(key,values){return '<div class="segment reader-setting-options">'+values.map(([value,label])=>btn('reader:setting',label,'data-key="'+key+'" data-value="'+value+'" aria-pressed="'+(String(settings()[key])===String(value))+'"',String(settings()[key])===String(value)?'active':'')).join('')+'</div>';}
  function typographyHTML(){const s=settings();return '<div class="reader-type-preview reader-font-'+(s.font==='sans'?'sans':'serif')+'" style="font-size:'+s.fontSize+'px;line-height:'+s.lineHeight+'">独上高楼，望尽天涯路。<small>每个人，都有自己的阅读节奏。</small></div><div class="reader-setting-line"><span>字号</span><div class="reader-size">'+btn('reader:size','−','data-step="-1" aria-label="减小字号" '+(s.fontSize<=16?'disabled':''),'icon-button')+'<output>'+s.fontSize+'</output>'+btn('reader:size','＋','data-step="1" aria-label="增大字号" '+(s.fontSize>=32?'disabled':''),'icon-button')+'</div></div><h3 class="reader-setting-title">字体</h3>'+settingChoices('font',[['serif','宋体 · 书页感'],['sans','黑体 · 清晰']])+'<h3 class="reader-setting-title">行距</h3>'+settingChoices('lineHeight',[[1.6,'紧凑'],[1.95,'舒适'],[2.25,'宽松']])+'<h3 class="reader-setting-title">页边距</h3>'+settingChoices('margin',[[18,'窄'],[26,'标准'],[34,'宽']])+'<h3 class="reader-setting-title">段落间距</h3>'+settingChoices('paragraphGap',[[12,'紧凑'],[22,'标准'],[30,'宽松']])+'<h3 class="reader-setting-title">纸张与光线</h3><div class="reader-theme-choices">'+[['paper','暖纸'],['white','素白'],['mint','浅绿'],['night','夜读']].map(([value,label])=>btn('reader:setting','<i></i>'+label,'data-key="readerTheme" data-value="'+value+'" aria-pressed="'+(s.readerTheme===value)+'"','reader-theme-choice theme-'+value+(s.readerTheme===value?' active':''))).join('')+'</div><h3 class="reader-setting-title">阅读方式</h3>'+settingChoices('readingMode',[['page','左右翻页'],['scroll','上下滚动']])+'<div class="reader-setting-line"><span>翻页后自动收起工具</span>'+btn('reader:setting',s.autoHide?'已开启':'已关闭','data-key="autoHide" data-value="'+!s.autoHide+'" aria-pressed="'+!!s.autoHide+'"','text-button')+'</div>'+btn('reader:reset-type','恢复默认排版','','reader-reset text-button');}
  function showTypography(){readerSheet('reader-typography','阅读排版',typographyHTML);}
  function setReadingSetting(key,value){const allowed={font:['serif','sans'],readerTheme:['paper','white','mint','night'],readingMode:['page','scroll'],lineHeight:[1.6,1.95,2.25],margin:[18,26,34],paragraphGap:[12,22,30]};if(key==='fontSize')value=Math.min(32,Math.max(16,Number(value)||22));else if(key==='autoHide')value=value===true||value==='true';else{if(['lineHeight','margin','paragraphGap'].includes(key))value=Number(value);if(!allowed[key]?.includes(value))return;}const body=document.getElementById('sheet-body'),top=body?.scrollTop||0;if(A.commit(s=>{s.settings[key]=value;})){A.readerRepaint({preservePosition:true});if(key==='readerTheme')showTypography();else A.refreshSheet();const next=document.getElementById('sheet-body');if(next)next.scrollTop=top;}}
  Object.assign(A.actions,{
    'reader:tools':()=>{if(A.ui.sheet)A.closeSheet();setTools(!A.ui.readerTools);},'reader:dismiss-hint':()=>{A.ui.readerHintSeen=true;const hint=document.getElementById('reader-hint');if(hint)hint.hidden=true;},
    'reader:prev':()=>step(-1),'reader:next':()=>step(1),'reader:restart':()=>{const b=active();if(b){delete b.completedManually;jump(0,0);}},
    'reader:catalog':showCatalog,'reader:chapter':el=>loadChapter(Number(el.dataset.index)),'reader:retry-chapter':()=>{const index=R.chapterJob?.index;if(index!==undefined)loadChapter(index);},
    'reader:source':()=>{const b=active();if(!b)return;if(b.type==='local'){A.toast('本地书籍无需换源。需要更新正文时，可以重新导入文件。');return;}A.closeSheet();A.openSourceSwitcher(b.id);},
    'reader:refresh':refreshChapter,'reader:retry-refresh':()=>{const c=R.refreshFailure;if(!currentContext(c)){A.closeSheet();return;}A.closeSheet();refreshChapter();},
    'reader:notes':showNotes,'reader:type':showTypography,'reader:bookmark':toggleBookmark,'reader:write':()=>writeNote(),'reader:edit-note':el=>writeNote(el.dataset.id),'reader:save-note':saveNote,'reader:close':()=>A.closeSheet(),
    'reader:record-tab':el=>{R.notesTab=el.dataset.tab==='bookmarks'?'bookmarks':'notes';refreshRecords();},
    'reader:delete-record':el=>removeRecord(el.dataset.kind==='bookmarks'?'bookmarks':'notes',el.dataset.id),
    'reader:record-open':el=>{const item=A.state[el.dataset.kind==='bookmarks'?'bookmarks':'notes'].find(x=>x.id===el.dataset.id),b=item&&A.book(item.bookId);if(!b){A.toast('这本书已被移除，摘记仍可导出');return;}b.position={chapter:item.chapter,offset:item.offset};A.openReader(b.id);},
    'reader:export':el=>exportRecords(el.dataset.id||A.ui.notesBookId||null),
    'reader:copy':async()=>{const selected=R.selection;if(!selected)return;try{await navigator.clipboard.writeText(selected.text);A.toast('已复制选中文字');}catch(_){A.toast('请使用系统菜单复制选中文字');}},
    'reader:discard-draft':()=>{const form=R.form;if(!form)return;A.confirm({title:'放弃这段草稿？',body:'原来的摘记与摘录不会改变。',danger:true,confirmLabel:'放弃草稿',onConfirm:()=>{if(A.commit(s=>{if(s.drafts)delete s.drafts[form.key];},{message:'草稿已放弃'})){delete drafts()[form.key];form.discarded=true;if(form.fromHub)showNotes();}}});},
    'reader:setting':el=>setReadingSetting(el.dataset.key,el.dataset.value),'reader:size':el=>setReadingSetting('fontSize',Number(settings().fontSize)+Number(el.dataset.step)),
    'reader:reset-type':()=>{if(A.commit(s=>Object.assign(s.settings,{fontSize:22,lineHeight:1.95,font:'serif',readerTheme:'paper',readingMode:'page',margin:26,paragraphGap:22,autoHide:true}),{message:'已恢复默认排版'})){A.readerRepaint({preservePosition:true});A.refreshSheet();}},
    'reader:more':()=>{const b=active();readerSheet('reader-more','阅读选项',()=>btn('book:detail',A.icon('book')+'书籍详情','data-id="'+e(b.id)+'"','sheet-row')+btn('reader:tools',A.icon('book')+'收起阅读工具','','sheet-row')+btn('reader:help',A.icon('info')+'阅读操作说明','','sheet-row'));},
    'reader:help':()=>readerSheet('reader-help','把注意力留给文字',()=>'<div class="reader-help"><p>轻点页面中间，同时呼出或收起上下工具。</p><p>轻点左右两侧，或左右滑动翻页；也可以使用键盘方向键。</p><p>长按选择文字，可以复制或写摘记。字号、边距和主题都在「排版」里。</p><p>阅读进度按整本目录与章内位置计算；刷新只重新载入已经保存的正文。</p></div>'),
    'notes:open':el=>{A.ui.notesBookId=el?.dataset?.id||null;A.navigate('notes',{back:A.ui.route});}
  });
  A.inputs['reader:catalog-query']=el=>{R.catalogQuery=el.value;const list=document.getElementById('reader-catalog-list');if(list)list.innerHTML=catalogList();};
  A.inputs['reader:thought']=el=>{if(!R.form)return;R.form.text=el.value;R.form.dirty=true;drafts()[R.form.key]={text:el.value,quote:R.form.quote};const label=document.getElementById('reader-draft-label');if(label)label.textContent='草稿已保留';};
})();
