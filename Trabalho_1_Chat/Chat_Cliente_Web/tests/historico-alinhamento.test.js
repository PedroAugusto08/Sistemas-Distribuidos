'use strict';
// Testes sem servidor: a renderização visual e o parser HTML do navegador exigem validação separada.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const {TextDecoder} = require('node:util');
const source = fs.readFileSync(require('node:path').join(__dirname, '../src/main/webapp/historico.js'), 'utf8');
let timer, html = '', nome = 'Pedro', erro = false;
function criarMensagem(texto, web = true) {
    const font = {textContent: texto, querySelector: () => web ? {textContent: texto} : null};
    const item = {propria: false, querySelector: () => font};
    item.classList = {toggle: (_, valor) => { item.propria = valor; }};
    return item;
}
const propria = criarMensagem('Pedro');
const outro = criarMensagem('Pedrinho');
const desktop = criarMensagem(' Pedro', false);
const semPrefixo = criarMensagem('Pedro', false);
const especial = criarMensagem('A & B <3');
const unicode = criarMensagem('João 😄');
const elementos = [propria, outro, desktop, semPrefixo, especial, unicode];
const imagem = {id: 'gif-antigo'};
const historico = {html: '', imagem, substituicoes: 0, querySelectorAll: () => elementos,
    insertAdjacentHTML: (_, value) => { historico.html += value; },
    set innerHTML(value) { this.substituicoes++; this.html = value; }, get innerHTML() { return this.html; }};
const rolagem = {scrollHeight: 1000, scrollTop: 0, clientHeight: 300, addEventListener() {}};
const novas = {hidden: true, addEventListener(_, fn) { this.click = fn; }};
const estado = {};
const ids = {historico, rolagem, novas, estado};
const resposta = () => ({ok: !erro, headers: {get: () => nome === null ? null : Buffer.from(nome).toString('base64')}, text: async () => html});
const context = vm.createContext({document: {getElementById: id => ids[id]}, fetch: async () => resposta(),
    setTimeout: fn => {timer = fn;}, TextDecoder, Uint8Array, atob: s => Buffer.from(s, 'base64').toString('binary')});
vm.runInContext(source, context);
const tick = () => new Promise(resolve => setImmediate(resolve));
const web = "<img src='/figurinhas/imagens/menino.png' width='30' height='30'><font size=\"+1\" color=\"black\"><b>Pedro</b></font>Diz: olá<img src='/figurinhas/emojis/risada.gif' width='30' height='30'><br>\n";
const figurinha = "<img src='/figurinhas/imagens/avatar.png' width='20' height='20'><font color='#000000'> Pedro</font><br><img src='/figurinhas/stickers/cat.gif' width='98' height='128'><br>\n";
(async () => {
    await tick();
    // ChatWeb.consultar usa String.join("\n", ...): o último registro não tem LF.
    html = web.trimEnd();
    await timer();
    assert.match(historico.html, /^<article class="mensagem">/, 'Primeira exibição deve produzir um balão, não HTML legado');
    assert.equal(propria.propria, true); // Sem esperar outra mensagem/consulta.
    assert.equal(propria.propria, true); assert.equal(outro.propria, false);
    assert.equal(desktop.propria, true); assert.equal(semPrefixo.propria, false);
    assert.equal(especial.propria, false);
    const antes = historico.html, substituicoes = historico.substituicoes;
    rolagem.scrollTop = 12; html += '\n' + figurinha.trimEnd();
    await timer(); assert.ok(historico.html.startsWith(antes)); assert.equal(historico.imagem, imagem);
    assert.equal(historico.substituicoes, substituicoes, 'Acréscimo não pode reconstruir os GIFs anteriores');
    assert.equal((historico.html.match(/<article class="mensagem">/g) || []).length, 2);
    assert.equal(rolagem.scrollTop, 12); assert.equal(novas.hidden, false);
    assert.match(historico.html, /stickers\/cat.gif/); assert.match(historico.html, /emojis\/risada.gif/);
    html = figurinha.trimEnd(); // Histórico substituído: último registro continua sem LF.
    await timer(); assert.equal(historico.substituicoes, substituicoes + 1);
    assert.match(historico.html, /^<article class="mensagem">/);
    assert.equal(desktop.propria, true);
    nome = 'Pedrinho'; await timer(); assert.equal(propria.propria, false); assert.equal(outro.propria, true);
    assert.equal(historico.imagem, imagem);
    nome = 'A & B <3'; await timer(); assert.equal(especial.propria, true); assert.equal(outro.propria, false);
    nome = 'João 😄'; await timer(); assert.equal(unicode.propria, true); assert.equal(especial.propria, false);
    nome = null; await timer(); assert.equal(especial.propria, false);
    const legado = 'sem cabeçalho<br>GIF<img src="/figurinhas/emojis/choro.gif"><br>\n';
    assert.match(context.formatarHistorico(legado), /mensagens-legadas/);
    assert.doesNotMatch(context.formatarHistorico(legado), /class="mensagem"/);
    const ambiguo = web.replace('Diz: olá', "<img src='/figurinhas/imagens/avatar.png' width='20' height='20'>");
    assert.match(context.formatarHistorico(ambiguo), /mensagens-legadas/);
    novas.click(); assert.equal(novas.hidden, true); assert.equal(rolagem.scrollTop, 1000);
    erro = true; await timer(); assert.match(estado.textContent, /Web desconectado/);
    console.log('PASSOU: classificação exata, sessão, caracteres especiais, legado, GIF, acréscimo e rolagem (DOM simulado).');
})().catch(e => {console.error(e); process.exitCode = 1;});
