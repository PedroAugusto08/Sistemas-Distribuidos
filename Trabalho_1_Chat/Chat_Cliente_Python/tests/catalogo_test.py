import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from chat import catalogo_local, ler_catalogo, interpretar_mensagem, nova_mensagem, quadros_imagem

RECURSOS = ler_catalogo(catalogo_local())
CAMINHOS = {r.caminho: r for r in RECURSOS if r.categoria != 'unicode'}
PASTA = Path(__file__).resolve().parents[2] / 'Recursos_Figurinhas/figurinhas'


class CatalogoTest(unittest.TestCase):
    def test_catalogo_e_dimensoes(self):
        self.assertEqual(len(CAMINHOS), 13)
        self.assertEqual(CAMINHOS['stickers/cat.gif'].dimensoes(), (98, 128))
        self.assertEqual(CAMINHOS['emojis/risada.gif'].dimensoes(), (30, 30))
        self.assertEqual(CAMINHOS['stickers/coruja-ola.png'].dimensoes(), (128, 128))
        dados = catalogo_local().replace(b'stickers/cat.gif', b'../cat.gif')
        with self.assertRaises(ValueError):
            ler_catalogo(dados)

    def test_compatibilidade_texto_e_remetente(self):
        m = nova_mensagem('João <3', 'A & B 😁', 'menino.png')
        self.assertIn('&lt;3', m['conteudo'])
        self.assertEqual(interpretar_mensagem(m, CAMINHOS)[:2], ('João <3', 'menino.png'))
        self.assertEqual(interpretar_mensagem(m, CAMINHOS)[3], ['A & B 😁'])
        web = {**m, 'remetente': 'Web', 'conteudo': "<img src='/figurinhas/imagens/menina.png' width='30' height='30'><font size=\"+1\" color=\"navy\"><b>Outro</b></font>Diz: olá<br>"}
        self.assertEqual(interpretar_mensagem(web, CAMINHOS), ('Web', 'menina.png', 'navy', ['olá']))
        legado = {**web, 'remetente': 'legado', 'timestamp': '1970-01-01T00:00:00Z'}
        self.assertEqual(interpretar_mensagem(legado, CAMINHOS)[0], 'Outro')
        antigo = {**m, 'conteudo': '<b>João &lt;3</b> Diz: texto legado<br>'}
        self.assertEqual(interpretar_mensagem(antigo, CAMINHOS)[3], ['texto legado'])
        self.assertEqual(interpretar_mensagem({**m, 'conteudo': '<img src="https://servidor/externo.gif">'}, CAMINHOS)[3], [])

    def test_imagens_independentes_e_animacao(self):
        for recurso in CAMINHOS.values():
            m = nova_mensagem('Python', '', recurso=recurso)
            self.assertEqual(interpretar_mensagem(m, CAMINHOS)[3], [recurso])
            self.assertIn(recurso.imagem_html(), m['conteudo'])
            quadros = quadros_imagem((PASTA / recurso.caminho).read_bytes(), recurso.dimensoes())
            self.assertLessEqual(max(quadros[0][0].size), max(recurso.dimensoes()))
            if recurso.categoria.endswith('gif'):
                self.assertGreater(len(quadros), 1)
                self.assertTrue(all(tempo > 0 for _, tempo in quadros))
                self.assertGreater(len({q.tobytes() for q, _ in quadros}), 1)
            else:
                self.assertEqual(len(quadros), 1)


if __name__ == '__main__':
    unittest.main()
