# Subway Auto Pilot2

Aplicativo auxiliar Android experimental para testar automação de gestos no Subway Surfers.

## O que faz
- Tela com botões para iniciar e parar.
- Serviço de acessibilidade para capturar a tela e enviar gestos.
- Heurística visual simples para tentar trocar de faixa, pular e deslizar.

## Requisitos
- Android 11 (API 30) ou superior.
- A permissão do Serviço de Acessibilidade precisa ser ativada manualmente nas Configurações do Android.

## Como usar
1. Instale o APK.
2. Abra Subway Auto Pilot2.
3. Toque em **Ativar permissão do bot** e habilite o serviço.
4. Abra o Subway Surfers.
5. Volte ao app auxiliar, toque em **INICIAR BOT** e retorne ao jogo.
6. Para interromper, volte ao app e toque em **PARAR BOT**, ou desative o serviço nas Configurações.

## Limitações importantes
Este é um protótipo. A leitura da tela usa amostragem de cores, não um modelo treinado para reconhecer cada obstáculo. Pode confundir cenário com obstáculo, escolher um gesto errado ou não reagir a tempo. Não promete partidas sem colisões. Teste primeiro em uma partida sem importância.

O app não altera o APK do jogo. Ele atua como um aplicativo auxiliar por meio da API de Acessibilidade do Android.

## Compilação
O workflow do GitHub Actions executa gradle assembleDebug a cada push para main e publica o APK de depuração como artefato da execução.
