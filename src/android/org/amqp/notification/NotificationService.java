package org.amqp.notification;

import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.os.Handler;
import android.os.Message;
import android.os.Messenger;
import android.util.Log;
import com.rabbitmq.client.*;

import org.apache.cordova.CordovaWebView;
import org.apache.cordova.CallbackContext;
import java.util.concurrent.TimeoutException;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.io.*;
import java.util.List;
import java.util.Hashtable;
import android.util.Pair;

public class NotificationService {

    protected Thread amqpThread;
    protected static Connection sendConnection;
    protected static Connection receiveConnection;
    private Channel temporaryChannel;
    private Hashtable<String, Channel> receiveChannels;
    private static Context serviceContext;

    protected void connect(JSONObject config) throws JSONException, IOException {
                ConnectionFactory factory = new ConnectionFactory();
                factory.setHost(config.getString("host"));
                factory.setUsername(config.getString("username"));
                factory.setPassword(config.getString("password"));
                factory.setVirtualHost(config.getString("virtualHost"));
                factory.setPort(config.getInt("port"));
                // factory.useSslProtocol("TLSv1.2");

                factory.setAutomaticRecoveryEnabled(false);
                factory.setHandshakeTimeout(5000);
                factory.setRequestedHeartbeat(30);
                factory.setNetworkRecoveryInterval(5000);
                if (sendConnection!=null && sendConnection.isOpen())
                    sendConnection.close();
                if (receiveConnection!=null && receiveConnection.isOpen())
                    receiveConnection.close();

                try {
                    sendConnection = factory.newConnection();
                    receiveConnection = factory.newConnection();
                } catch (TimeoutException e) {
                    e.printStackTrace();
                    throw new IOException(e.getMessage());
                }

                Log.e("RabbitMQ", "Connection established");

                sendConnection.addShutdownListener(cause -> {
                    if (!cause.isInitiatedByApplication()) {
                        Log.e("RabbitMQ", "Connection lost: " + cause.getMessage());
                        String js = "window.push.onConnectionLost()";
                        Push.cordovaWebView.sendJavascript("javascript:" + js);
                    }
                });
                
                receiveConnection.addShutdownListener(cause -> {
                    if (!cause.isInitiatedByApplication()) {
                        Log.e("RabbitMQ", "Connection lost: " + cause.getMessage());
                        String js = "window.push.onConnectionLost()";
                        Push.cordovaWebView.sendJavascript("javascript:" + js);
                    }
                });

    }

    public void listenQueue(String queueName) throws JSONException, IOException {
                if (receiveConnection == null || !receiveConnection.isOpen()) {
                    throw new IOException("Connection is not open");
                }

                Log.e("RabbitMQ Message", "Consumer cancelled: consumer_" + queueName);

                try {
                    Channel ch = this.receiveChannels.get("channel_" + queueName);
                    ch.basicQos(1);
                    ch.basicConsume(queueName, false, "consumer_" + queueName, new DefaultConsumer(ch) {
                        @Override
                        public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties,
                                byte[] body) throws IOException {

                            Push.proceedNotification(new PushNotification(new String(body), envelope.getDeliveryTag()));
                        }
                    }); 
                } catch (Exception ex) {
                    ex.printStackTrace();
                    if (this.receiveChannels == null) 
                        this.receiveChannels = new Hashtable<String, Channel>();
                    this.receiveChannels.put("channel_" + queueName, receiveConnection.createChannel());
                    this.listenQueue(queueName);
                    return;
                }

                Log.e("RabbitMQ", "Listening on queue: " + queueName);

    }

    public void sendAck(long deliveryTag, String queueName) throws IOException {
        Channel ch = this.receiveChannels.get("channel_" + queueName);
        ch.basicAck(deliveryTag, false);
    }

    public void sendReject(long deliveryTag, String queueName) throws IOException {
        Channel ch = this.receiveChannels.get("channel_" + queueName);
        ch.basicReject(deliveryTag, true);
    }

    public void sendMessage(String message, String exchange, String routingKey) throws IOException, TimeoutException {
            if (sendConnection == null || !sendConnection.isOpen()) {
                throw new IOException("Connection is not open");
            }
            Channel channel = this.sendConnection.createChannel();
            channel.basicPublish(exchange, routingKey, MessageProperties.PERSISTENT_BASIC, message.getBytes("utf-8"));
            channel.close();
    }

    public void closeConnection() throws IOException {
        if (sendConnection != null && sendConnection.isOpen())
            this.sendConnection.close();

        if (receiveConnection != null && receiveConnection.isOpen())
            this.receiveConnection.close();
    }

}
