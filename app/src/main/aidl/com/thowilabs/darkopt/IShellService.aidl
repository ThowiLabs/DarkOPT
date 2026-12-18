package com.thowilabs.darkopt;

interface IShellService {
    String exec(String command) = 1;
    void destroy() = 16777114;
}
