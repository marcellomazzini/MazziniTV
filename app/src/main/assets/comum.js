/* Regras usadas pela TV e pelo painel. Sintaxe simples de propósito: muitas TVs têm WebView antigo. */
var REPO='marcellomazzini/MazziniTV';
var LIB=[['Disney+','disney-plus'],['Downloader','downloader'],['Globoplay','globo-play'],['LocalSend','local-send'],['Netflix','netflix'],['Nuvio','nuvio'],['Pluto TV','pluto-tv'],['Prime Video','primevideo'],['RetroArch','retro-arch'],['SaimoTV','saimotv'],['SmartTube','smart-tube'],['Spotify','spotify'],['TuneIn','tune-in'],['TV ao Vivo','tv-ao-vivo'],['UniTV','unitv'],['YouTube','youtube'],['Arquivos','arquivos'],['Google Drive','google-drive'],['Apple TV','apple-tv',/^appletv/],['HBO Max','hbo-max',/^(hbo)?max$/],['Paramount+','paramount',/^paramount/],['Telecine','telecine',/^telecine/],['Claro tv+','claro-tv',/^claro(tv|now)/],['Looke','looke',/^looke/],['NetMovies','netmovies',/^netmovies/],['Google Play Store','google-play',/^(google)?play(store|loja)?$/],['Aptoide TV','aptoide-tv',/^aptoide/]];
LIB.sort(function(a,b){return simples(a[0])<simples(b[0])?-1:1});
/* O ícone da biblioteca para um app, pelo nome que ele tem na TV. */
function libDe(nome){var n=simples(nome);return LIB.filter(function(z){return z[2]?z[2].test(n):simples(z[0])===n})[0]||null}
/* Como achar cada app na TV. "@" é uma função da TV: o app muda conforme a marca. */
var SEIS=[
  ['TV ao Vivo','tv-ao-vivo','@tv',['com.google.android.tv','com.android.tv','com.mediatek.wwtv.tvcenter','org.droidtv.playtv','com.tcl.tv','com.sony.dtv.tvx'],/^(tv|livetv|tvaovivo|aovivo|canais|canaisaovivo|livechannels)$/],
  ['YouTube','youtube','com.google.android.youtube.tv',['com.google.android.youtube.tv','com.google.android.youtube','com.amazon.firetv.youtube'],/^youtube$/],
  ['Netflix','netflix','com.netflix.ninja',['com.netflix.ninja','com.netflix.mediaclient'],/^netflix$/],
  ['Spotify','spotify','com.spotify.tv.android',['com.spotify.tv.android','com.spotify.music'],/^spotify/],
  ['Nuvio','nuvio','com.nuvio.tv',['com.nuvio.tv','com.nuvio.app'],/^nuvio/],
  ['RetroArch','retro-arch','com.retroarch',['com.retroarch','com.retroarch.aarch64','com.retroarch.ra32'],/^retroarch/],
  ['UniTV','unitv','@unitv',[],/^unitv/],
  ['Arquivos','arquivos','@arquivos',['com.google.android.documentsui','com.android.documentsui','com.droidlogic.FileBrower','com.softwinner.TvdFileManager','com.lonelycatgames.Xplore','com.alphainventor.filemanager','com.cxinventor.file.explorer'],/arquivos|^files$|filemanager|fileexplorer|filebrowser|explorador/],
  ['Google Drive','google-drive','com.google.android.apps.docs',['com.google.android.apps.docs'],/^(google)?drive$/]];
/* O app de um favorito nesta TV: o próprio, o equivalente da marca ou nada. tem: as funções da TV que existem aqui. */
function appAqui(p,apps,tem){
  if(apps.some(function(a){return a.pkg===p}))return p;
  var s=SEIS.filter(function(x){return x[2]===p||x[3].indexOf(p)>=0})[0],q=s?achaApp(s,apps):'';
  if(p.charAt(0)!=='@')return q;
  return q||['@tv','@arquivos'].indexOf(p)>=0&&(!tem||tem[p]!==false)||['@tv','@arquivos','@unitv'].indexOf(p)<0?p:''}
function simples(s){s=String(s||'').toLowerCase();if(s.normalize)s=s.normalize('NFD');return s.replace(/[^a-z0-9]/g,'')}
function achaApp(p,apps){var i,j;for(i=0;i<p[3].length;i++)for(j=0;j<apps.length;j++)if(apps[j].pkg===p[3][i])return p[3][i];for(j=0;j<apps.length;j++)if(p[4].test(simples(apps[j].name)))return apps[j].pkg;return ''}
/* De fábrica são estes seis, em uma fileira. A segunda só aparece com mais de 6 apps ligados. */
function appsPadrao(apps){
  return ['tv-ao-vivo','nuvio','youtube','netflix','spotify','retro-arch'].map(function(n,i){var s=SEIS.filter(function(z){return z[1]===n})[0];return {id:i+1,pkg:(n!=='tv-ao-vivo'&&achaApp(s,apps))||s[2],nome:s[0],ic:n}});
}
/* A tela Todos os apps: os instalados por último primeiro. Com ordem feita no painel, vale ela, e só os novos vão para o topo. Cada um com o ícone escolhido lá, o dos favoritos, o da biblioteca ou o original. */
function iconeDe(c,a){
  var x=c.todos.ic[a.pkg],f,l;if(x&&x.ic)return {ic:x.ic,img:x.img};
  f=(c.apps||[]).filter(function(z){return z.pkg===a.pkg&&z.ic!=='original'})[0];if(f)return {ic:f.ic,img:f.img};
  l=libDe(a.name);return {ic:l?l[1]:'original'};
}
function listaTodos(c,apps,tudo){
  var o=c.todos.ordem,p=function(a){return o.indexOf(a.pkg)};
  return apps.map(function(a,i){var x=iconeDe(c,a);return {pkg:a.pkg,nome:a.name,ic:x.ic,img:x.img,off:!!(c.todos.ic[a.pkg]||{}).off,faixa:a.faixa,ins:a.ins||0,i:i,p:p(a)}}).sort(function(a,b){return a.p-b.p||b.ins-a.ins||a.i-b.i}).filter(function(a){return tudo||!a.off});
}
/* ---------- atalhos do menu Home ---------- */
/* Funções da TV que um ícone pode abrir, além dos apps instalados. */
var FUNCOES=[['@home','Home original da TV'],['@hdmi','Entradas HDMI'],['@tv','TV ao vivo'],['@arquivos','Arquivos'],['@web','Navegador'],['@loja','Loja de apps'],['@config','Configurações do Android'],['@todos','Todos os apps'],['@ajustes','Ajustes do Mazzini TV']];
var IC={info:'<circle cx="12" cy="12" r="9.200" stroke-width="2"/><path stroke-width="2.600" d="M12 11.300v5.200M12 7.500h.01"/>',mais1:'<path d="M12 5v14M5 12h14"/>',lua:'<path d="M19.500 14.500A8 8 0 019.500 4.500a8 8 0 1010 10z"/>',jornal:'<path d="M4 5h13v14H6a2 2 0 01-2-2zM17 9h3v8a2 2 0 01-2 2M7.500 8.500h6M7.500 12h6M7.500 15.500h6"/>',desf:'<path d="M8 5L4 9l4 4M4 9h10.500a5.500 5.500 0 010 11H9"/>',lixo:'<path d="M4.500 7h15M9 7V4.500h6V7M6.500 7l1 13h9l1-13M10 11v5.500M14 11v5.500"/>',play:'<path fill="currentColor" stroke="none" d="M7 4.500v15l12.500-7.500z"/>',volta0:'<path d="M4 11l8-7 8 7M6.500 9.500V20h11V9.500M9.500 15h5M12.500 12.500L15 15l-2.500 2.500"/>',olho:'<path d="M3 12s3.300-6 9-6 9 6 9 6-3.300 6-9 6-9-6-9-6z"/><circle cx="12" cy="12" r="2.600"/><path d="M4.500 4.500l15 15"/>',casa:'<path d="M4 11l8-7 8 7v8.500a1 1 0 01-1 1h-4.500v-6h-5v6H5a1 1 0 01-1-1z"/>',hdmi:'<path d="M3 8h18v5l-2.500 3h-13L3 13z"/><path d="M7 11.500h10"/>',pasta:'<path d="M3 6.500a1.500 1.500 0 011.500-1.500H9l2 2.500h8.500A1.500 1.500 0 0121 9v9a1.500 1.500 0 01-1.500 1.500h-15A1.500 1.500 0 013 18z"/>',
  enviar:'<path d="M12 21v-9M8.500 15L12 11.500l3.500 3.500M7 17a7 7 0 1110 0M4.500 19.500a10.500 10.500 0 1115 0"/>',engrenagem:'<circle cx="12" cy="12" r="3.200"/><path d="M12 2.500v3M12 18.500v3M2.500 12h3M18.500 12h3M5.300 5.300l2.100 2.100M16.600 16.600l2.100 2.100M5.300 18.700l2.100-2.100M16.600 7.400l2.100-2.100"/><circle cx="12" cy="12" r="6.800"/>',grade:'<rect x="4" y="4" width="6" height="6" rx="1.500"/><rect x="14" y="4" width="6" height="6" rx="1.500"/><rect x="4" y="14" width="6" height="6" rx="1.500"/><rect x="14" y="14" width="6" height="6" rx="1.500"/>',
  tv:'<rect x="2.500" y="4" width="19" height="13" rx="2"/><path d="M8 21h8"/>',som:'<path d="M11 5L6 9H3v6h3l5 4zM15 9a4.500 4.500 0 010 6M18 6a9 9 0 010 12"/>',mudo:'<path d="M11 5L6 9H3v6h3l5 4zM16 9.500l5 5M21 9.500l-5 5"/>',nota:'<path d="M9 18V5.500l10-2V16"/><circle cx="6.500" cy="18" r="2.500"/><circle cx="16.500" cy="16" r="2.500"/>',
  jogo:'<path d="M7 7h10a5 5 0 014.800 6.400l-.8 2.700a2.700 2.700 0 01-4.800.6L15 15H9l-1.200 1.700a2.700 2.700 0 01-4.800-.6l-.8-2.700A5 5 0 017 7zM7.500 9.500v3M6 11h3M15.500 11h.01M17.500 11h.01"/>',baixar:'<path d="M12 3.500v11M7.500 10.500L12 15l4.500-4.500M4.500 17v2a1.500 1.500 0 001.500 1.500h12a1.500 1.500 0 001.500-1.500v-2"/>',loja:'<path d="M5 8h14l1 12H4zM8.500 8a3.500 3.500 0 017 0"/>',nuvem:'<path d="M7 18.500a4.500 4.500 0 01-.4-9A6 6 0 0118 10.500a4 4 0 01-.5 8z"/>',globo:'<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c5 5 5 13 0 18M12 3c-5 5-5 13 0 18"/>',coracao:'<path d="M12 20C6.500 16 3.500 12.800 3.500 9.200A4.400 4.400 0 0112 7.600a4.400 4.400 0 018.500 1.600C20.500 12.800 17.500 16 12 20z"/>',troca:'<path d="M4 8h13M13.500 4.500L17 8l-3.500 3.500M20 16H7M10.500 12.500L7 16l3.500 3.500"/>',estrela:'<path d="M12 3.500l2.600 5.300 5.900.9-4.300 4.100 1 5.800L12 16.900l-5.200 2.700 1-5.800-4.300-4.100 5.900-.9z"/>',
  cel:'<rect x="7" y="2.500" width="10" height="19" rx="2.500"/><path d="M11 18.500h2"/>',cfg:'<rect x="3" y="3.800" width="18" height="7.400" rx="3.700"/><circle cx="6.900" cy="7.500" r="1.700" fill="currentColor" stroke="none"/><path fill="currentColor" fill-rule="evenodd" stroke="none" d="M6.600 12.700h10.800a4 4 0 010 8H6.600a4 4 0 010-8zM17.300 14.300a2.400 2.400 0 100 4.800 2.400 2.400 0 000-4.800z"/>',pessoa:'<circle cx="12" cy="8.500" r="4"/><path d="M4.500 20.500a7.500 7.500 0 0115 0"/>',wifi:'<path d="M2.500 9a14 14 0 0119 0M5.800 12.700a9 9 0 0112.400 0M9 16.300a4.500 4.500 0 016 0M12 19.800h.01"/>',cabo:'<rect x="9" y="3" width="6" height="5" rx="1"/><rect x="3" y="16" width="6" height="5" rx="1"/><rect x="15" y="16" width="6" height="5" rx="1"/><path d="M12 8v4M6 16v-4h12v4"/>',
  bt:'<path d="M7 7.500L16.500 16.500L12 21V3L16.500 7.500L7 16.500"/>',nova:'<path d="M20 12a8 8 0 11-2.300-5.700M20 3.500v4h-4"/>',volta:'<path d="M20 12H5M11 6l-6 6 6 6"/>',ok:'<path d="M5 12.500l4.500 4.500L19 7.500"/>'};
var ICF={'@home':'casa','@hdmi':'hdmi','@tv':'tv','@arquivos':'pasta','@web':'globo','@loja':'loja','@config':'engrenagem','@todos':'grade','@ajustes':'cfg'};
/* Os que podem ser escolhidos no painel. */
var ICS=['casa','hdmi','pasta','enviar','baixar','engrenagem','grade','tv','nota','jogo','loja','nuvem','globo','estrela','cel','wifi','bt'];
function svg(n,x){return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+(IC[n]||IC.estrela)+(x||'')+'</svg>'}
function atalhosPadrao(){return [['@hdmi','HDMI','hdmi'],['@arquivos','Arquivos','pasta'],['org.localsend.localsend_app','AirDrop','enviar'],['com.esaba.downloader','Downloader','baixar'],['@loja','Loja de Apps','loja'],['@web','Navegador','globo'],['@todos','Todos os Apps','grade']].map(function(a,i){return {id:i+1,pkg:a[0],nome:a[1],ic:a[2]}})}

/* Rádios favoritas, com o link de compartilhar do TuneIn. */
var RADIOS=[['Classic Pan','seUu3'],['Antena 1','seAGM'],['Alpha','seldb'],['Scalla','seIod'],['Nova Brasil','selgc'],['Rock 89','seFet'],['Kiss','sekHv'],['Jovem Pan','seO42'],['Metropolitana','sekUX'],['Mix','seFER'],['Disney','sfy8p'],['Energia 97','sepNn'],['Gazeta','sekVI'],['Nativa','seO65'],['Band','sez7X'],['Transcontinental','selXA'],['Tomorrowland','sfA9L']];
function radioNome(l){for(var i=0;i<RADIOS.length;i++)if(new RegExp('tun\\.in/'+RADIOS[i][1]+'$').test(txt(l)))return RADIOS[i][0];return ''}
function ehTuneIn(l){return /^(https?:\/\/)?([\w-]+\.)*(tun\.in|tunein\.com)\//i.test(txt(l))}
function esc(s){return String(s==null?'':s).replace(/[&<>"']/g,function(c){return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]})}
function txt(s){return String(s==null?'':s).trim()}
function corOk(h){return /^#[0-9a-f]{6}$/i.test(h||'')}
function lum(h){function f(i){var c=parseInt(h.slice(i,i+2),16)/255;return c<=.03928?c/12.92:Math.pow((c+.055)/1.055,2.4)}return .2126*f(1)+.7152*f(3)+.0722*f(5)}
function link(s){s=txt(s);return s&&!/^[a-z][a-z0-9+.-]*:/i.test(s)?'https://'+s:s}
function versao(s){var m=/(\d+)\.(\d+)/.exec(s||'');return m?[+m[1],+m[2]]:null}
function solto(s){s=String(s||'').toLowerCase();if(s.normalize)s=s.normalize('NFD').replace(/[\u0300-\u036f]/g,'');return ' '+s.replace(/[^a-z0-9]+/g,' ').trim()+' '}
function palavras(s){return String(s||'').split(/[,;\n]/).map(function(p){return solto(p).trim()}).filter(Boolean)}
function temPalavra(t,l){t=solto(t);return l.some(function(p){return t.indexOf(' '+p+' ')>=0||t.indexOf(' '+p+'s ')>=0})}
var PESADAS='morte, morrer, morre, morreu, morto, morta, falece, faleceu, assassinato, assassino, assassina, assassinado, assassinada, homicídio, feminicídio, estupro, abuso sexual, tiroteio, baleado, baleada, esfaqueado, esfaqueada, acidente, tragédia, suicídio, corpo encontrado, sequestro';
function chaveNot(s){var h=5381,g=52711,i,c;s=simples(s);for(i=0;i<s.length;i++){c=s.charCodeAt(i);h=(h*33^c)>>>0;g=(g*31+c)>>>0}return h.toString(36)+g.toString(36)}

/* ---------- notícias ---------- */
/* Fontes prontas: [código, nome, o que traz, geral]. As "gerais" também falam de música e famosos. Os endereços estão em Server.kt. */
var PRONTAS=[['estacaonerd','Estação Nerd','Filmes, séries e bilheteria'],['legiao','Legião dos Heróis','Heróis, séries e animes'],['mixseries','Mix de Séries','Séries e doramas'],['cineset','Cine Set','Cinema e premiações'],['poltrona','Poltrona Nerd','Trailers e estreias'],['cinepop','CinePOP','Filmes e trailers'],['papelpop','Papelpop','TV, séries e música',1],['rollingstone','Rolling Stone Brasil','Cinema, TV e música',1],['g1pop','G1 Pop & Arte','Cinema, TV e música',1],['ilustrada','Folha Ilustrada','Cultura, TV e cinema',1]];
var LIGADAS=['estacaonerd','legiao','mixseries','cineset'];
var TEMA='filme, série, cinema, trailer, teaser, temporada, episódio, streaming, Netflix, Prime Video, Disney, HBO, Globoplay, Apple TV, Paramount, Pixar, Marvel, DC, estreia, elenco, bilheteria, Oscar, Emmy, Globo de Ouro, novela, ator, atriz, atores, atrizes, cineasta, diretor, diretora, personagem, sequência, spin-off, remake, animação, anime, dorama, documentário, minissérie, reality';
function pronta(r){for(var i=0;i<PRONTAS.length;i++)if(PRONTAS[i][0]===r)return PRONTAS[i];return null}
function nomeFonte(f){var p=pronta(f.r);return p?p[1]:f.r==='busca'?'Google Notícias':txt(f.nome)||txt(f.link).replace(/^https?:\/\/(www\.)?/,'').replace(/\/.*$/,'')||'Notícias'}
function quando(d){if(!d)return '';var m=Math.round((Date.now()-d)/60000);return m<2?'agora há pouco':m<60?'há '+m+' min':m<1440?'há '+Math.floor(m/60)+' h':m<2880?'ontem':'há '+Math.floor(m/1440)+' dias'}
/* O que passa no rodapé: filtrado, sem repetir e com uma de cada fonte por vez, das mais novas para as mais antigas. */
function listaNot(c,rss){
  var n=c.noticias,nao=palavras(n.nao).concat(n.pesadas?palavras(PESADAS):[]),tema=palavras(TEMA),vi={},ls=[],r=[],m=0,i;
  if(!n.on)return r;
  n.fontes.forEach(function(f){
    if(!f.on)return;var p=pronta(f.r),so=p?p[3]&&n.tema:f.r==='outro'&&f.tema,l=[];
    (rss||[]).forEach(function(x){
      if(x.o!==f.id||(so&&!temPalavra(x.t,tema))||(nao.length&&temPalavra(x.t,nao)))return;
      var k=chaveNot(x.t);if(vi[k])return;vi[k]=1;l.push({k:k,t:x.t,f:x.s||nomeFonte(f),d:x.d||0})});
    l.sort(function(a,b){return b.d-a.d});if(l.length)ls.push(l);m=Math.max(m,l.length)});
  for(i=0;i<m;i++)ls.forEach(function(l){if(l[i])r.push(l[i])});
  return r;
}

/* ---------- filmes e séries ---------- */
/* Streaming do TMDB e o app dele na TV. */
var STREAM=[[/netflix/i,/^netflix$/],[/prime video/i,/^(amazon)?primevideo/],[/disney/i,/^disney/],[/^(hbo )?max|hbo/i,/^(hbo)?max$/],[/globoplay/i,/^globoplay/],[/apple tv/i,/^appletv/],[/paramount/i,/^paramount/],[/crunchyroll/i,/^crunchyroll/],[/telecine/i,/^telecine/],[/mubi/i,/^mubi/],[/looke/i,/^looke/],[/net ?movies/i,/^netmovies/],[/claro/i,/^claro/],[/vivo/i,/^vivo(play|tv)/],[/pluto/i,/^pluto/]];
/* Até a 1.1 a escolha era gravada com o número do TMDB. */
var SERVN={8:'netflix',119:'prime',337:'disney',350:'apple',1899:'hbo',384:'hbo',531:'paramount',307:'globoplay',227:'telecine',300:'pluto',19:'netmovies',47:'looke'};
function servs(l){return (Array.isArray(l)?l:[]).map(function(x){return typeof x==='number'?SERVN[x]:x}).filter(function(x,i,a){return x&&a.indexOf(x)===i})}
/* O Nuvio instalado nesta TV, se houver. */
function nuvioDe(apps){return (apps||[]).filter(function(a){return a.pkg==='com.nuvio.tv'||a.pkg==='com.nuvio.app'})[0]||null}
function appDo(nome,apps){var i,j;for(i=0;i<STREAM.length;i++)if(STREAM[i][0].test(nome))for(j=0;j<(apps||[]).length;j++)if(STREAM[i][1].test(simples(apps[j].name)))return apps[j];return null}
function listaFilmes(l,ruim){return (l||[]).filter(function(x){return !(ruim&&ruim[x.img])}).map(function(x){return {id:'f'+x.tipo+x.id,n:x.id,capa:x.capa||'',t:x.t,img:x.img,l:x.l,filme:true,serie:x.tipo==='tv',onde:x.onde||[],m:x.m||'',g:x.g||[],cont:x.cont||''}})}
/* Gêneros para dizer do que gosta. Os números de cada um no TMDB estão em Gosto.kt. */
var GENS=[['acao','Ação'],['aventura','Aventura'],['comedia','Comédia'],['drama','Drama'],['suspense','Suspense'],['misterio','Mistério'],['crime','Crime'],['terror','Terror'],['ficcao','Ficção científica'],['fantasia','Fantasia'],['romance','Romance'],['familia','Família e infantil'],['animacao','Animação'],['anime','Anime'],['documentario','Documentário'],['guerra','Guerra'],['historia','História'],['faroeste','Faroeste'],['musica','Música'],['reality','Reality show']];
function ehFora(c,x){return c.gosto.fora.some(function(o){return o.id===x.n&&o.tipo===(x.serie?'tv':'movie')})}
/* Transições entre as imagens do fundo: as mesmas do TV Indoor. */
var TRANS=[['Simples',[['nenhuma','Nenhuma'],['fade','Suave (fade)'],['lado','Deslizar para o lado'],['cima','Deslizar para cima'],['zoom','Zoom']]],['Efeitos de cinema',[['faixas','Faixas verticais com desfoque'],['diagonal','Faixas diagonais com sombra'],['parallax','Parallax em camadas'],['push','Zoom de impacto'],['whip','Giro rápido de câmera'],['preto','Fade para preto']]]];
function todasTrans(){return TRANS[0][1].concat(TRANS[1][1])}
function transNome(k){return todasTrans().filter(function(x){return x[0]===k}).map(function(x){return x[1]})[0]||''}
/* ---------- plano de fundo ---------- */
function ytId(l){var m=/(?:[?&]v=|youtu\.be\/|\/shorts\/|\/embed\/|\/live\/)([\w-]{11})/.exec(l||'');return m&&/youtu/.test(l)?m[1]:''}
function galeria(c){return c.fundo.itens.filter(function(x){return !x.off&&x.url})}

/* ---------- configuração ---------- */
var CORES={destaque:'#d6d6da',texto:'#ffffff',fundo:'#000000'};
function padrao(c){
  c=c||{};
  ['nome','logo','logoO','logoM','cidade','foto','navegador'].forEach(function(k){if(typeof c[k]!=='string')c[k]=''});
  c.cores=Object.assign({},CORES,c.cores||{});for(var k in CORES)if(!corOk(c.cores[k]))c.cores[k]=CORES[k];
  if(c.ligar===undefined)c.ligar=true;if(c.casa===undefined)c.casa=true; /* Fire TV: abrir sozinho ao ligar */
  var n=c.noticias=Object.assign({on:false,vel:1,tema:true,pesadas:false,nao:'',fontes:[]},c.noticias||{});
  /* Na 1.17, as notícias passaram a vir desligadas. Quem ligar depois continua com elas. */
  if(!n.v){n.on=false;n.v=2}
  if([1,2,3].indexOf(n.vel)<0)n.vel=1;delete n.cor;
  /* As prontas estão sempre na lista, ligadas ou não, com número fixo. */
  var suas=n.fontes.filter(function(f){return f.r==='outro'||f.r==='busca'});
  n.fontes=PRONTAS.map(function(p,i){var v=n.fontes.filter(function(f){return f.r===p[0]})[0];return {id:i+1,r:p[0],on:v?v.on!==false:LIGADAS.indexOf(p[0])>=0}}).concat(suas);
  suas.forEach(function(f){f.on=f.on!==false});
  var fi=c.filmes=Object.assign({filmes:true,series:true,servicos:[]},c.filmes||{});fi.servicos=servs(fi.servicos);
  var fu=c.fundo=Object.assign({modo:'tmdb',seg:15,itens:[],yt:'',trans:'fade'},c.fundo||{});if(['tmdb','galeria','youtube','cor'].indexOf(fu.modo)<0)fu.modo='tmdb';
  if(!transNome(fu.trans))fu.trans='fade';if(!Array.isArray(c.favoritos))c.favoritos=[];
  if(!Array.isArray(fu.itens))fu.itens=[];fu.seg=Math.max(6,Math.min(300,+fu.seg||15));
  /* Na 1.2 o menu Home mudou de lugar: os que vinham prontos na 1.1 saem uma vez. Dá para pôr de volta no painel. */
  if(!Array.isArray(c.atalhos))c.atalhos=atalhosPadrao();
  else if(!c.homeOk)c.atalhos=c.atalhos.filter(function(a){return ['@home','@loja','@config','@ajustes'].indexOf(a.pkg)<0});
  /* Na 1.17 entrou o Navegador, antes de Todos os apps. Quem tirar depois continua sem ele. */
  if(!c.webV){c.webV=1;if(c.atalhos.length<16&&!c.atalhos.some(function(a){return a.pkg==='@web'})){
    var iw=c.atalhos.map(function(a){return a.pkg}).indexOf('@todos'),mi=Math.max.apply(null,c.atalhos.map(function(a){return +a.id||0}).concat(Date.now()));c.atalhos.splice(iw<0?c.atalhos.length:iw,0,{id:mi+1,pkg:'@web',nome:'Navegador',ic:'globo'})}}
  c.homeOk=true;c.nuvio=Object.assign({capa:'app',cont:true},c.nuvio||{});
  /* Na 1.16, o Continuar assistindo passou a vir ligado. Quem desligar depois continua desligado. */
  if(!c.nuvio.v){c.nuvio.cont=true;c.nuvio.v=2}
  /* Quem ficou com 7 na soma dos apps de fábrica antigos com os novos volta aos seis. Com algum app escolhido pela pessoa, só sai o UniTV. */
  if((c.appsV||0)<3){if(c.appsV&&Array.isArray(c.apps)&&c.apps.length===7){
    var fab=['tv-ao-vivo','nuvio','youtube','netflix','spotify','retro-arch','unitv'];
    if(c.apps.every(function(a){return fab.indexOf(a.ic)>=0}))delete c.apps;else if(c.apps.some(function(a){return a.ic==='unitv'}))c.apps=c.apps.filter(function(a){return a.ic!=='unitv'})}
    if(c.appsV)c.appsV=3}
  /* Quem ainda tinha os cinco apps de fábrica antigos recebe os novos. */
  if(!c.appsV){c.appsV=3;if(Array.isArray(c.apps)&&c.apps.map(function(a){return a.ic}).join()==='tv-ao-vivo,youtube,netflix,spotify,unitv')delete c.apps}if(c.nuvio.capa!=='nuvio')c.nuvio.capa='app';if(!Array.isArray(c.rodape))c.rodape=[];
  /* Barra do topo: o que aparece e os ícones de Home e Ajustes (vazio = o de fábrica). */
  c.barra=Object.assign({som:true,home:true,perfil:true,icHome:'',icAj:''},c.barra||{});
  if(c.hdmi!=='app')c.hdmi='tv';
  /* Descanso de tela. apaga: depois de quantos minutos de descanso a TV pode dormir (0 = nunca). */
  var de=c.descanso=Object.assign({on:true,min:3,modo:'filmes',itens:[],seg:20,relogio:'canto',data:true,clima:true,apaga:60},c.descanso||{});if(!Array.isArray(de.itens))de.itens=[];
  if(['galeria','filmes','relogio'].indexOf(de.modo)<0)de.modo='filmes';if(['canto','centro','nao'].indexOf(de.relogio)<0)de.relogio='canto';
  de.min=[1,3,15,30,60].indexOf(+de.min)<0?3:+de.min;de.seg=Math.max(8,Math.min(300,+de.seg||20));de.apaga=[0,30,60,120].indexOf(+de.apaga)<0?60:+de.apaga;
  var go=c.gosto=Object.assign({mix:'meio',sim:[],nao:[],fora:[],nuvio:true},c.gosto||{});if(['novos','meio','voce'].indexOf(go.mix)<0)go.mix='meio';
  ['sim','nao','fora'].forEach(function(k){if(!Array.isArray(go[k]))go[k]=[]});
  var tp=c.top=Object.assign({on:true,filmes:true,series:true,servicos:[]},c.top||{});tp.servicos=servs(tp.servicos);
  var ta=c.todos=Object.assign({ic:{},ordem:[]},c.todos||{});if(!Array.isArray(ta.ordem))ta.ordem=[];
  var m=c.musica=Object.assign({on:false,fonte:'radio',radio:'',listas:[]},c.musica||{});
  if(m.fonte!=='spotify')m.fonte='radio';if(!Array.isArray(m.listas))m.listas=[];
  return c;
}
/* Playlists do Spotify que dá para abrir, na ordem do painel. */
function playlistBoa(l){return /(playlist|album|artist)[/:][A-Za-z0-9]+/.test(l||'')}
function playlists(c){return c.musica.listas.filter(function(x){return playlistBoa(x.link)}).map(function(x,i){return {id:x.id,link:x.link,nome:txt(x.nome)||'Playlist '+(i+1)}})}
function qrSvg(t){
  try{qrcode.stringToBytes=qrcode.stringToBytesFuncs['UTF-8'];var q=qrcode(0,'M');q.addData(t);q.make();return q.createSvgTag({cellSize:1,margin:0,scalable:true})}catch(e){return ''}
}
