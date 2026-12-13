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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import android.util.Pair;

public class NotificationService {

    protected Thread amqpThread;
    protected static Connection sendConnection;
    protected static Connection receiveConnection;
    private Channel temporaryChannel;
    private Hashtable<String, Channel> receiveChannels;
    // JS gets a delivery id instead of the raw delivery tag. A tag only means something on the channel that
    // delivered it, so the ack goes back to that channel, never to a newer one opened after a reconnect.
    private static final AtomicLong nextDeliveryId = new AtomicLong();
    private final ConcurrentHashMap<Long, Pair<Channel, Long>> deliveries = new ConcurrentHashMap<>();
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
                deliveries.clear();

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

                            long deliveryId = nextDeliveryId.incrementAndGet();
                            deliveries.put(deliveryId, new Pair<>(getChannel(), envelope.getDeliveryTag()));
                            Push.proceedNotification(new PushNotification(new String(body), deliveryId));
                        }
                    }); 
                    // A channel the broker closes on its own (e.g. after a bad ack) leaves the connection up, so the
                    // connection listeners never notice. Added only once consuming, so the failed attempts of the
                    // retry below don't each trigger a reconnect.
                    ch.addShutdownListener(cause -> {
                        // Channel-level errors only: losing the connection is already reported by the connection listener.
                        if (!cause.isInitiatedByApplication() && !cause.isHardError() && Push.cordovaWebView != null) {
                            Log.e("RabbitMQ", "Receive channel closed: " + cause.getMessage());
                            Push.cordovaWebView.sendJavascript("javascript:window.push.onConnectionLost()");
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

    public void sendAck(long deliveryId, String queueName) throws IOException {
        Pair<Channel, Long> d = deliveries.remove(deliveryId);
        if (d == null || !d.first.isOpen()) {
            // Its channel is gone: RabbitMQ has already requeued the message.
            Log.e("RabbitMQ", "Skipping ack for stale delivery " + deliveryId);
            return;
        }
        d.first.basicAck(d.second, false);
    }

    public void sendReject(long deliveryId, String queueName) throws IOException {
        Pair<Channel, Long> d = deliveries.remove(deliveryId);
        if (d == null || !d.first.isOpen()) {
            // Its channel is gone: RabbitMQ has already requeued the message.
            Log.e("RabbitMQ", "Skipping reject for stale delivery " + deliveryId);
            return;
        }
        d.first.basicReject(d.second, true);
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
