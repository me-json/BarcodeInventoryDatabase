function card(title, note) {
  const node=el('section','','panel report');
  node.append(el('h2',title),el('p',note));
  return node;
}
function svgNode(name, attrs) {
  const node=document.createElementNS('http://www.w3.org/2000/svg',name);
  for (const [key,val] of Object.entries(attrs)) node.setAttribute(key,val);
  return node;
}
function bars(title,note,entries) {
  const node=card(title,note);
  const max=entries.reduce((m,[,n])=>Math.max(m,n),1);
  if (!entries.length) node.append(empty('No data yet'));
  for (const [label,n] of entries) {
    const row=el('div','','bar');
    const scale=svgNode('svg',{viewBox:'0 0 100 8',preserveAspectRatio:'none','aria-hidden':true});
    scale.append(svgNode('rect',{width:100*n/max,height:8,rx:1}));
    row.append(el('span',label),scale,el('b',n.toLocaleString()));
    node.append(row);
  }
  return node;
}
function distribution(outcome) {
  const {name,entries,timed,summary,mean}=outcome;
  const node=card('Time to '+name,'First assignment to first move into this group · '+timed+' of '+entries+' items timed');
  if (!timed) {
    node.append(empty('Waiting for a complete assignment and move.'));
    return node;
  }
  const fmt=n=>n.toLocaleString(undefined,{maximumFractionDigits:1});
  const [min,q1,median,q3,max]=summary;
  const stats=el('div','','stats');
  for (const [label,text] of [['Median',fmt(median)+' days'],['Average',fmt(mean)+' days'],['Middle 50%',fmt(q1)+'–'+fmt(q3)]]) {
    const block=el('div','');
    block.append(el('small',label),el('strong',text));
    stats.append(block);
  }
  const plot=svgNode('svg',{viewBox:'0 0 440 64',class:'plot','aria-hidden':true});
  const x=n=>max===min?220:5+430*(n-min)/(max-min);
  plot.append(svgNode('path',{d:'M5 32H435 M5 21V43 M435 21V43',stroke:'#73959e',opacity:max===min?0:1}),
    svgNode('rect',{x:x(q1),y:12,width:x(q3)-x(q1),height:40,rx:5,fill:'#91e1d0'}),
    svgNode('path',{d:'M'+x(median)+' 6v52',stroke:'#005e56','stroke-width':4}));
  node.append(stats,plot,el('div','Min '+fmt(min)+'  ·  Q1 '+fmt(q1)+'  ·  Median '+fmt(median)+'  ·  Q3 '+fmt(q3)+'  ·  Max '+fmt(max)+' days','sub'));
  return node;
}
function drawReport(data) {
  const charts=$('charts');
  charts.replaceChildren();
  for (const o of data.outcomes) {
    charts.append(distribution(o),bars(o.name+' by month','Distinct items by first observed entry · UTC',Object.entries(o.months)));
  }
  charts.append(bars('Current inventory','Items in each group now',Object.entries(data.occupancy)),
    bars('Inventory age','Since first assignment · excludes current outcomes',Object.entries(data.age)),
    bars('Group transitions','Every move between groups, including repeat entries',data.transitions.map(t=>[t.from+' → '+t.to,t.count])),
    bars('Scan volume','All recorded scans by input',Object.entries(data.scans)));
  const details=el('details','','boxes');
  details.append(el('summary','Container occupancy ▾'),bars('Items per container','Currently occupied containers',Object.entries(data.containers)));
  charts.append(details);
}
async function showReports() {
  clearTimeout(timer);
  active?.abort();
  active=new AbortController();
  const signal=active.signal;
  view='analytics';
  window.history.replaceState(null,'','?view=analytics');
  for (const id of ['inventory','history','analytics']) $(id).setAttribute('aria-pressed',id===view);
  $('reports').hidden=false;
  document.querySelector('.layout').hidden=true;
  document.querySelector('.heading details').hidden=true;
  $('count').hidden=true;
  $('title').textContent='Analytics';
  $('status').textContent='Snapshot';
  $('asof').textContent='Calculating…';
  try {
    const report=await fetchPage('/api/analytics',signal);
    if (signal.aborted) return;
    drawReport(report);
    document.body.classList.remove('off');
    $('asof').textContent='All recorded history · Updated '+new Date().toLocaleTimeString();
  } catch(e) {
    if (signal.aborted) return;
    document.body.classList.add('off');
    $('charts').replaceChildren();
    $('asof').textContent='Could not load analytics. Try refreshing.';
  }
}
