package com.knox.bilgebot;

public class TickThread extends Thread
{
    private final BilgeBot bot;
    private volatile boolean running = true;

    public TickThread(BilgeBot bot)
    {
        super("Bot Tick Thread");
        this.bot = bot;
        setDaemon(true);
    }

    public void shutdown()
    {
        running = false;
        interrupt();
    }

    @Override
    public void run()
    {
        try
        {
            while (running && !isInterrupted())
            {
                bot.tick();
            }
        }
        catch (Throwable t)
        {
            t.printStackTrace();
            // Optional: signal UI that the thread crashed, or attempt restart.
        }
    }
}
