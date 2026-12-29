const $ = id => document.getElementById(id);
const pageSize = 15;
const dialog = document.querySelector('dialog');
const actions = {SELECTED:'Selected',ASSIGNED:'Assigned',CONFIRMED:'Confirmed',MOVED:'Moved',NO_CONTAINER:'No container'};
const paths = {SELECTED:'M4 7l8-4 8 4v10l-8 4-8-4z M4 7l8 4 8-4M12 11v10',MOVED:'M3 8h17l-4-4M21 16H4l4 4',ASSIGNED:'M5 12h14M12 5v14',CONFIRMED:'M4 12l5 5L20 6',NO_CONTAINER:'M12 4v10M12 18v1'};
let view, offset, active, timer, depth, selected;
function el(tag, text, cls) {
  const node = document.createElement(tag);
  node.textContent = text;
  if (cls) node.className = cls;
  return node;
}
function date(value, short=false) {
  if (!value) return '—';
  const iso = value.replace(' ','T');
  const d = new Date(/T[0-9:.]+$/.test(iso) ? iso+'Z' : iso);
  return isNaN(d) ? value : d.toLocaleString('en-US', {
    ...(short ? {} : {month:'short',day:'numeric',year:'numeric'}),hour:'numeric',minute:'2-digit',second:short?'2-digit':undefined
  });
}
function eventRow(row, compact=false) {
  const {barcode,action,previous_container:from,new_container:to} = row;
  const clickable = !dialog.open && action !== 'SELECTED';
  const line = el(clickable?'button':'div','','event');
  const icon = el('span','','icon '+action);
  const svg = document.createElementNS('http://www.w3.org/2000/svg','svg');
  svg.setAttribute('viewBox','0 0 24 24');
  const path = document.createElementNS(svg.namespaceURI,'path');
  path.setAttribute('d',paths[action] || '');
  svg.append(path);
  icon.append(svg);
  const label = el('span',barcode+' · '+(actions[action] || action));
  const location = action==='MOVED' ? from+' → '+to : action==='SELECTED' ? '' : to;
  label.append(el('span',[location,row.scanner_id,compact?null:row.transport].filter(Boolean).join(' · '),'sub'));
  const stamp = el('time',date(row.scanned_at,compact && new Date(row.scanned_at).toDateString()===new Date().toDateString()));
  stamp.title = row.scanned_at;
  line.append(icon,label,stamp);
  if (clickable) line.onclick = () => showItem(barcode);
  return line;
}
function highlighted(value, cls, needle) {
  const node = el('span', value, cls);
  const start = needle ? value.toLowerCase().indexOf(needle.toLowerCase()) : -1;
  if (start >= 0) {
    const end = start + needle.length;
    node.replaceChildren(value.slice(0,start),el('mark',value.slice(start,end)),value.slice(end));
  }
  return node;
}
function inventoryRow(row) {
  const line = el('button','','row');
  const box = row.container_barcode;
  const q = $('search').value.trim();
  line.append(highlighted(row.item_barcode,'code',q),
    highlighted(box || '—',box==='CSOLD'?'badge sold':'badge',/^[0-9]+$/.test(q)?'':q),
    el('time',date(row.updated)),el('span','›','arrow'));
  line.onclick = () => showItem(row.item_barcode);
  return line;
}
function empty(text) { return el('div',text,'empty'); }
async function fetchPage(url, signal) {
  const response = await fetch(url,{signal});
  if (!response.ok) throw Error(response.status);
  return response.json();
}
function showItem(barcode) {
  selected = barcode;
  depth = 15;
  $('sku').textContent = barcode;
  $('timeline').replaceChildren(empty('Loading…'));
  $('more').hidden = $('newer').hidden = true;
  dialog.showModal();
  refresh();
}
$('newer').onclick = () => {depth -= 15; refresh();};
$('more').onclick = () => {depth += 15; refresh();};
$('close').onclick = () => dialog.close();
dialog.onclose = () => {selected = null; refresh();};
function filters() {
  const params = new URLSearchParams();
  if ($('search').value) params.set('q',$('search').value);
  const key = view==='history'?'action':'container';
  if ($(key).value) params.set(key==='container'?'container_barcode':key,$(key).value);
  return params;
}
function save() {
  const p = filters();
  p.set('view',view);
  if (offset) p.set('offset',offset);
  window.history.replaceState(null,'','?'+p);
}
function render(data) {
  const items = view==='inventory';
  if (data.logo && !$('logo').src) { $('logo').src='/logo'; $('logo').hidden=false; }
  $('count').textContent = data.total.toLocaleString()+' '+(items?'item':'scan')+(data.total===1?'':'s');
  const nodes = [];
  if (items) {
    const labels = el('div','','row labels');
    labels.append(...['SKU','CONTAINER','UPDATED'].map(s => el('span',s)));
    nodes.push(labels);
  }
  nodes.push(...data.rows.map(r => items?inventoryRow(r):eventRow(r)));
  if (!data.rows.length) nodes.push(empty('No matches. Try a different search or clear the filters.'));
  $('results').replaceChildren(...nodes);
  $('range').textContent = data.total ? (offset+1)+'–'+(offset+data.rows.length)+' of '+data.total.toLocaleString() : '0 results';
  $('prev').disabled = !offset;
  $('next').disabled = offset+pageSize>=data.total;

}
let lastPage, lastLive;
async function refresh() {
  clearTimeout(timer);
  active?.abort();
  active = new AbortController();
  const signal = active.signal;
  const url = '/api/'+view+'?'+filters();
  for (const fmt of ['csv','json']) $(fmt).href=url+'&format='+fmt;
  try {
    const [data,live,detail] = await Promise.all([
      fetchPage(url+'&offset='+offset,signal), fetchPage('/api/history?limit=8',signal),
      selected && fetchPage('/api/history?barcode='+encodeURIComponent(selected)+'&limit=15&offset='+(depth-15),signal)
    ]);
    if (signal.aborted) return;
    if (offset && !data.rows.length) { offset=0; save(); return refresh(); }
    $('analytics').hidden = !data.analytics;
    if (data.analytics && requestedAnalytics) {
      requestedAnalytics=false;
      if (data.logo) { $('logo').src='/logo'; $('logo').hidden=false; }
      return showReports();
    }
    const key = JSON.stringify([view,filters().toString(),data]);
    const recent = JSON.stringify(live);
    if (!selected && key!==lastPage) {
      render(data);
      lastPage=key;
    }
    if (!selected && recent!==lastLive) {
      $('live').replaceChildren(...(live.rows.length?live.rows.map(r=>eventRow(r,true)):[empty('Waiting for scans')]));
      lastLive=recent;
    }
    if (detail) {
      $('timeline').replaceChildren(...(detail.rows.length?detail.rows.map(r=>eventRow(r)):[empty('No recorded history for this item.')]));
      $('newer').hidden = depth<=15;
      $('more').hidden = depth>=detail.total;
    }
    document.body.classList.remove('off');
    $('status').textContent='Live';
  } catch(e) {
    if (!signal.aborted) {
      document.body.classList.add('off');
      $('status').textContent='Offline · retrying';
      $('results').replaceChildren(empty('Unable to load inventory. Retrying…'));
      $('live').replaceChildren(empty('Connection lost'));
      if (selected) $('timeline').replaceChildren(empty('Connection lost'));
      lastPage=lastLive=null;
    }
  } finally {
    if (!signal.aborted) timer=setTimeout(refresh,3000);
  }
}
function openView(name, p=new URLSearchParams()) {
  requestedAnalytics=false;
  view=name;
  $('reports').hidden=true;
  document.querySelector('.layout').hidden=false;
  document.querySelector('details').hidden=false;
  $('count').hidden=false;
  $('analytics').setAttribute('aria-pressed',false);
  const items=view==='inventory';
  $('title').textContent=items?'Inventory':'Scan history';
  for (const id of ['inventory','history']) $(id).setAttribute('aria-pressed',id===view);
  $('container').hidden=!items;
  $('action').hidden=items;
  $('search').placeholder=items?'Search SKU or container':'Search barcode, container or scanner';
  $('search').value=p.get('q') || p.get('sku') || '';
  $('container').value=p.get('container_barcode') || '';
  $('action').value=p.get('action') || '';
  offset=Math.max(0,parseInt(p.get('offset'))||0);
  save(); refresh();
}
for (const id of ['search','container','action']) {
  $(id).oninput=()=>{offset=0; save(); refresh();};
}
$('prev').onclick=()=>{offset-=pageSize;save();refresh();};
$('next').onclick=()=>{offset+=pageSize;save();refresh();};
$('inventory').onclick=()=>openView('inventory');
$('full').onclick=$('history').onclick=()=>{openView('history');window.scrollTo(0,0);};
document.addEventListener('click',e=>{if (!e.target.closest('summary')) document.querySelector('details').open=false;});
const initial = new URLSearchParams(location.search);
$('analytics').onclick=$('reload').onclick=showReports;
let requestedAnalytics=false;
const requested=initial.get('view');
openView(requested==='history'?'history':'inventory',initial);
requestedAnalytics=requested==='analytics';
