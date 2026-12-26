import sys; sys.path.insert(0,sys.argv[1]); from edit import edit
P='src/main/resources/application.properties'
edit(P,'''app.mail.from=${MAIL_FROM:no-reply@stockempresas.example}
# Infinite by default. Each one limits a step of the conversation, not the whole mail.
''','''app.mail.from=${MAIL_FROM:no-reply@stockempresas.example}
# Turn it on for a real server: it encrypts the connection and sends nothing if the server cannot.
spring.mail.properties.mail.smtp.starttls.enable=${MAIL_STARTTLS:false}
spring.mail.properties.mail.smtp.starttls.required=${MAIL_STARTTLS:false}
# Infinite by default. Each one limits a step of the conversation, not the whole mail.
# They work with smtp, also with spring.mail.ssl.enabled=true, but not with the smtps protocol.
''')
edit('../compose.yaml','''      MAIL_FROM: ${MAIL_FROM:-no-reply@stockempresas.example}
''','''      MAIL_FROM: ${MAIL_FROM:-no-reply@stockempresas.example}
      MAIL_STARTTLS: ${MAIL_STARTTLS:-false}
''')
