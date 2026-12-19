# Trama

A Trama é um teclado Android que reúne QWERTY, Cantos, Radial e Adaptativo em uma única instalação. A digitação, as sugestões em português brasileiro e inglês americano e o aprendizado funcionam no aparelho.

## Instalação

1. Em um aparelho com **Android 8.0 ou mais recente**, baixe o arquivo `trama-<versão>.apk` na [página de releases](https://github.com/KevinAssis/trama-android/releases/latest).
2. Abra o APK para instalar. Se o Android solicitar, permita que o aplicativo que abriu o arquivo instale o pacote.
3. Abra a **Trama**, toque em **Ativar teclado** e habilite a Trama nos ajustes do Android. Depois, use **Selecionar Trama**.
4. Experimente a prévia ou abra **Testar o teclado Android em um campo de texto**. Alterne os modos na barra superior do próprio teclado.

O APK do release usa a mesma assinatura das versões anteriores da Trama. A instalação por cima atualiza o aplicativo e mantém o perfil no aparelho.

## Como digitar

| Modo | Gesto |
| --- | --- |
| **QWERTY** | Toque nas letras ou deslize pelas teclas de uma palavra. Escolha outra leitura do gesto na faixa de sugestões. Segure uma vogal para ver os acentos. |
| **Cantos** | Toque para usar o caractere central ou arraste para a diagonal indicada na tecla. No padrão, o ponto e copiar estão no `c`, e a vírgula e colar estão no `v`. Em **Digitação**, personalize o centro e as diagonais das letras e da pontuação, além das diagonais do ⌫. As posições aceitam caracteres, sequências Unicode e atalhos. Você pode atribuir setas, avanço por palavra, Shift, Ctrl, Alt, Meta e Fn ou selecionar F1 a F12 diretamente. |
| **Radial** | Os caracteres aparecem ao redor de quatro linhas. Deslize do centro até um alvo e volte ou solte para confirmar. Também é possível girar entre os setores. O lado e o número de setores cruzados determinam a seleção. |
| **Adaptativo** | Toque nos alvos ou arraste de um caractere ao próximo. Uma mudança de direção ou breve parada ajuda a confirmar um alvo no traçado. Cruze a seta de uma lateral para trocar de página durante o gesto. As posições ficam estáveis enquanto o dedo está na tela. |

No **Adaptativo**, o espaço pode aparecer como alvo flutuante ou no centro. Com o alvo flutuante, o círculo indica a página. Escolhendo o centro, toque nele ou selecione-o no traçado para inserir espaço. Também é possível habilitar espaço ao soltar o dedo.

O toque no **⌫** apaga um caractere atrás. Segure o ⌫ ou mantenha o dedo na diagonal de exclusão para repetir. Em QWERTY e Cantos, o ⌫ e o Shift usam a altura da área de digitação. No modo Cantos, **↙** apaga a palavra anterior, **↗** apaga o caractere à frente e **↘** apaga a palavra à frente. Habilite essas diagonais nos demais modos pelo ajuste **Diagonais do ⌫ nos outros modos**. O botão **⋯** abre as ferramentas de edição e a sigla na faixa de sugestões alterna **PT+EN**, **PT** e **EN**.

Em **Cantos**, Ctrl, Alt, Meta e Fn ficam armados até a próxima tecla compatível. Fn combina com **1 a 0**, **-** e **=** para enviar **F1 a F12**. Os atalhos chegam ao aplicativo que está recebendo a digitação. O comportamento de cada combinação depende desse aplicativo.

## Ajustes e aprendizado

- Em **Digitação**, use os botões da prévia para escolher o modo que quer ajustar. Cada modo guarda suas próprias alturas para teclas, fileira inferior, sugestões e barra de modos. A prévia acompanha os ajustes de fonte, afastamento e trilha.
- **Maiúscula automática no início de frase** começa habilitada em campos de texto comuns. Ela aciona o Shift no início do texto, em uma nova linha e depois de pontuação de fim de frase. **Voltar à página principal depois de digitar** é opcional e sai da página extra após inserir um caractere, ao fim do gesto.
- O histórico é compartilhado entre os quatro modos. Usar QWERTY ou Cantos alimenta o Adaptativo. Em **Aprendizado**, **Peso do uso recente** ajusta a influência das contagens recentes sobre as sugestões. **Mobilidade do modo adaptativo** controla quanto os alvos se reorganizam. Valores baixos favorecem posições mais estáveis.
- Em **Aparência**, há dezoito temas e um editor com prévia para personalizar cores, bordas, arredondamento e as cores de toque e arraste.

As sugestões combinam os léxicos iniciais com frequências de uso e contagens locais de palavras, pares, trios e transições entre caracteres. O modelo considera o contexto próximo ao cursor e distingue texto comum de trechos com símbolos de código. As correções de texto digitado são oferecidas para confirmação na barra de sugestões. Mantenha a palavra digitada pressionada nessa barra para salvá-la no dicionário pessoal.

## Privacidade e backup

A digitação e o aprendizado funcionam offline. Ao abrir a Trama ou usar o teclado, o app consulta o release estável no GitHub em segundo plano. Se houver um APK oficial mais recente, aparece um botão para abri-lo diretamente no GitHub e baixar pelo navegador. A consulta envia apenas a requisição de versão do release. Campos protegidos e campos que desabilitam o aprendizado personalizado ficam fora do histórico. **Exportar backup** grava um JSON no local escolhido pelo seletor de arquivos do Android. O arquivo contém configurações, temas, teclas personalizadas, dicionário pessoal e aprendizado, incluindo palavras e sequências aprendidas. **Restaurar backup** substitui o perfil após confirmação.

## Compilar

Use JDK, Python 3, Android SDK Platform 36 e Build Tools 36.0.0. O script localiza o SDK por `ANDROID_SDK_ROOT` ou `ANDROID_HOME`.

```sh
./tools/test-model.sh
./tools/build-apk.sh
```

O script gera e verifica o APK assinado em `dist/`. A primeira compilação local cria uma chave em `build/apk/local-signing.jks`. Use a mesma chave para atualizar instalações feitas com a sua compilação. Para fornecer outra chave, configure `TRAMA_KEYSTORE`, `TRAMA_KEY_ALIAS` e `TRAMA_KS_PASS`. Este último aceita o formato do apksigner, como `env:NOME_DA_VARIAVEL`.

Para regenerar os léxicos a partir das bases Hunspell incluídas, execute `python3 tools/make-dictionaries.py`. As contagens de frequência e os avisos de distribuição acompanham o APK.

## Créditos e fontes

- **Unexpected Keyboard, de Julow e colaboradores.** O modo Cantos adapta as posições de símbolos do QWERTY US. O arquivo de dados do layout conserva a atribuição e os termos GPL-3.0 da fonte. [Layout de referência](https://github.com/Julow/Unexpected-Keyboard/blob/241e034a3f10f0c276d81a19c4f78412183c8d4e/srcs/layouts/latn_qwerty_us.xml) · [Aviso do layout](assets/layouts/NOTICE.txt)
- **8pen e 8VIM.** Os gestos de seleção em torno de um centro inspiraram o modo Radial. [Demonstração original do 8pen](https://www.youtube.com/watch?v=q3OuCR0EpGo) · [8VIM](https://github.com/8VIM/8VIM)
- **VERO e LibreOffice.** A base Hunspell de português brasileiro vem de Raimundo Santos Moura e colaboradores. O aviso original descreve as opções de licença LGPLv3 e Mozilla Public License. [Fonte do VERO](https://github.com/LibreOffice/dictionaries/blob/master/pt_BR/README_en.txt) · [Aviso incluído](assets/dictionaries/README_pt_BR.txt)
- **SCOWL e LibreOffice.** A base de inglês americano deriva do SCOWL, com suas fontes e permissões documentadas pelo projeto. [Fonte do dicionário en-US](https://github.com/LibreOffice/dictionaries/blob/master/en/README_en_US.txt) · [Aviso incluído](assets/dictionaries/README_en_US.txt)
- **FrequencyWords, de Hermit Dave.** As listas de frequência PT-BR e EN vêm de OpenSubtitles 2018 e são distribuídas sob CC BY-SA 4.0. [Fonte das listas](https://github.com/hermitdave/FrequencyWords/tree/525f9b560de45753a5ea01069454e72e9aa541c6/content/2018) · [Aviso incluído](assets/frequency/NOTICE.txt)
