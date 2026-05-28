# Front-end Xadrez Web

Este front-end foi criado dentro do próprio projeto Spring Boot, em:

`src/main/resources/static`

Assim, ao rodar o backend, o front abre no navegador pelo mesmo endereço da API.

## Como executar

1. Abrir o projeto no VS Code ou IntelliJ.
2. Rodar a aplicação Spring Boot.
3. Acessar no navegador:

`http://localhost:8080`

## Funcionalidades implementadas no front

- Tela inicial responsiva.
- Cadastro de usuário.
- Login de usuário.
- Perfil do usuário.
- Atualização de usuário.
- Exclusão de usuário.
- Listagem de usuários para demonstrar CRUD.
- Histórico de partidas do usuário.
- Procurar partida.
- Cancelar busca de partida.
- Criar partida manual para apresentação.
- Tela de jogo com tabuleiro 8x8.
- Seleção de origem e destino da jogada.
- Envio da jogada para o backend.
- Atualização manual e automática do tabuleiro.
- Mensagem para partida não encontrada.

## Observação importante

O backend não possui WebSocket. Por isso, a atualização em tempo real foi simulada com polling, ou seja, o front consulta o tabuleiro automaticamente a cada alguns segundos.
