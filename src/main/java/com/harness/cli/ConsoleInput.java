package com.harness.cli;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.BufferedReader;
import java.io.Console;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

@Configuration
public class ConsoleInput {
    @Bean
    public BufferedReader consoleReader() {
        return new BufferedReader(new InputStreamReader(System.in, charset()));
    }


    /**
     * С клавиатуры байты приходят в кодовой странице консоли, её называет {@code stdin.encoding}.
     * {@code console.charset()} не подходит: это кодировка вывода, она идёт за {@code -Dstdout.encoding=UTF-8}.
     * Из файла или конвейера текст подают программы, и они пишут UTF-8.
     */
    private static Charset charset() {
        Console console = System.console();
        return console != null && console.isTerminal()
                ? Charset.forName(System.getProperty("stdin.encoding"), StandardCharsets.UTF_8)
                : StandardCharsets.UTF_8;
    }
}
