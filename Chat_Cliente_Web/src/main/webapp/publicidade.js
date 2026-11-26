(() => {
    const imagem = document.getElementById('publicidade');
    function conectar() {
        const url = new URL('publicidade', location.href);
        url.protocol = 'wss:';
        const socket = new WebSocket(url);
        socket.onmessage = evento => {
            if (evento.data !== '1' && evento.data !== '2') return;
            imagem.src = '/figurinhas/propagandas/' + evento.data + '.png';
            imagem.hidden = false;
        };
        socket.onclose = () => setTimeout(conectar, 2000);
    }
    conectar();
})();
